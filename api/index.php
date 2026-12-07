<?php
declare(strict_types=1);

$config = require __DIR__ . '/config.php';

header('Content-Type: application/json; charset=utf-8');
header('Access-Control-Allow-Origin: ' . $config['allowed_origin']);
header('Access-Control-Allow-Headers: Authorization, Content-Type');
header('Access-Control-Allow-Methods: GET, POST, PUT, OPTIONS');
if ($_SERVER['REQUEST_METHOD'] === 'OPTIONS') { http_response_code(204); exit; }

function respond(int $code, array $data): never {
    http_response_code($code);
    echo json_encode($data, JSON_UNESCAPED_UNICODE);
    exit;
}

function fail(int $code, string $msg): never { respond($code, ['error' => $msg]); }

try {
    $pdo = new PDO($config['db_dsn'], $config['db_user'], $config['db_pass'], [
        PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
        PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
    ]);
} catch (Throwable $e) {
    fail(500, 'Database unavailable');
}

$method = $_SERVER['REQUEST_METHOD'];
$path   = '/' . trim(parse_url($_SERVER['REQUEST_URI'], PHP_URL_PATH), '/');
$path   = preg_replace('#^/api#', '', $path) ?: '/';
$body   = json_decode(file_get_contents('php://input') ?: '[]', true) ?: [];

function authUser(PDO $pdo, bool $required = true): ?array {
    $h = $_SERVER['HTTP_AUTHORIZATION'] ?? '';
    if (!preg_match('/^Bearer\s+(\S+)$/', $h, $m)) {
        if ($required) fail(401, 'Missing token');
        return null;
    }
    $st = $pdo->prepare('SELECT u.* FROM api_tokens t JOIN users u ON u.id = t.user_id
                         WHERE t.token_hash = ? AND t.expires_at > NOW()');
    $st->execute([hash('sha256', $m[1])]);
    $u = $st->fetch();
    if (!$u) { if ($required) fail(401, 'Invalid or expired token'); return null; }
    if ($u['is_suspended']) fail(403, 'Account suspended');
    return $u;
}

function issueToken(PDO $pdo, array $config, int $userId): string {
    $token = bin2hex(random_bytes(32));
    $pdo->prepare("INSERT INTO api_tokens (token_hash, user_id, expires_at)
                   VALUES (?, ?, NOW() + (? || ' days')::interval)")
        ->execute([hash('sha256', $token), $userId, (string)$config['token_ttl_days']]);
    return $token;
}

function publicUser(array $u): array {
    return ['id' => (int)$u['id'], 'full_name' => $u['full_name'], 'email' => $u['email'],
            'role' => $u['role'], 'is_verified' => (bool)$u['is_verified']];
}

function pgArray(string $s): array {
    $s = trim($s, '{}');
    return $s === '' ? [] : array_map(fn($x) => trim($x, '"'), explode(',', $s));
}

function toPgArray(array $a): string {
    return '{' . implode(',', array_map(fn($x) => '"' . str_replace(['\\', '"'], ['\\\\', '\\"'], trim((string)$x)) . '"', $a)) . '}';
}

function formatCompanion(array $r): array {
    return [
        'id' => (int)$r['user_id'], 'name' => $r['full_name'], 'headline' => $r['headline'],
        'bio' => $r['bio'], 'city' => $r['city'], 'hourly_rate' => (float)$r['hourly_rate'],
        'currency' => $r['currency'], 'activities' => pgArray($r['activities']),
        'languages' => pgArray($r['languages']), 'is_available' => (bool)$r['is_available'],
        'avg_rating' => (float)$r['avg_rating'], 'review_count' => (int)$r['review_count'],
        'is_verified' => (bool)$r['is_verified'],
    ];
}

function refreshRating(PDO $pdo, int $companionId): void {
    $pdo->prepare('UPDATE companion_profiles SET
        avg_rating = COALESCE((SELECT ROUND(AVG(rating)::numeric, 2) FROM reviews WHERE companion_id = ?), 0),
        review_count = (SELECT COUNT(*) FROM reviews WHERE companion_id = ?)
        WHERE user_id = ?')->execute([$companionId, $companionId, $companionId]);
}

// ---------- AUTH ----------
if ($method === 'POST' && $path === '/auth/register') {
    $name  = trim((string)($body['full_name'] ?? ''));
    $email = strtolower(trim((string)($body['email'] ?? '')));
    $pass  = (string)($body['password'] ?? '');
    $role  = ($body['role'] ?? 'client') === 'companion' ? 'companion' : 'client';
    if ($name === '' || !filter_var($email, FILTER_VALIDATE_EMAIL) || strlen($pass) < 8)
        fail(422, 'Name, valid email and password (8+ chars) required');
    $st = $pdo->prepare('SELECT 1 FROM users WHERE email = ?');
    $st->execute([$email]);
    if ($st->fetch()) fail(409, 'Email already registered');
    $st = $pdo->prepare('INSERT INTO users (full_name, email, phone, password_hash, role)
                         VALUES (?, ?, ?, ?, ?) RETURNING *');
    $st->execute([$name, $email, $body['phone'] ?? null, password_hash($pass, PASSWORD_DEFAULT), $role]);
    $u = $st->fetch();
    respond(201, ['token' => issueToken($pdo, $config, (int)$u['id']), 'user' => publicUser($u)]);
}

if ($method === 'POST' && $path === '/auth/login') {
    $st = $pdo->prepare('SELECT * FROM users WHERE email = ?');
    $st->execute([strtolower(trim((string)($body['email'] ?? '')))]);
    $u = $st->fetch();
    if (!$u || !password_verify((string)($body['password'] ?? ''), $u['password_hash']))
        fail(401, 'Wrong email or password');
    if ($u['is_suspended']) fail(403, 'Account suspended');
    respond(200, ['token' => issueToken($pdo, $config, (int)$u['id']), 'user' => publicUser($u)]);
}

if ($method === 'GET' && $path === '/me') {
    respond(200, ['user' => publicUser(authUser($pdo))]);
}

// ---------- COMPANIONS ----------
if ($method === 'GET' && $path === '/companions') {
    $sql = 'SELECT cp.*, u.full_name, u.is_verified FROM companion_profiles cp
            JOIN users u ON u.id = cp.user_id
            WHERE cp.is_available AND NOT u.is_suspended';
    $args = [];
    if (!empty($_GET['city']))     { $sql .= ' AND LOWER(cp.city) = LOWER(?)'; $args[] = $_GET['city']; }
    if (!empty($_GET['max_rate'])) { $sql .= ' AND cp.hourly_rate <= ?'; $args[] = (float)$_GET['max_rate']; }
    if (!empty($_GET['min_rating'])) { $sql .= ' AND cp.avg_rating >= ?'; $args[] = (float)$_GET['min_rating']; }
    if (!empty($_GET['activity'])) { $sql .= ' AND ? = ANY(cp.activities)'; $args[] = $_GET['activity']; }
    $sql .= ' ORDER BY cp.avg_rating DESC, cp.review_count DESC LIMIT 50';
    $st = $pdo->prepare($sql);
    $st->execute($args);
    respond(200, ['companions' => array_map('formatCompanion', $st->fetchAll())]);
}

if ($method === 'GET' && preg_match('#^/companions/(\d+)$#', $path, $m)) {
    $st = $pdo->prepare('SELECT cp.*, u.full_name, u.is_verified FROM companion_profiles cp
                         JOIN users u ON u.id = cp.user_id WHERE cp.user_id = ?');
    $st->execute([$m[1]]);
    $c = $st->fetch();
    if (!$c) fail(404, 'Companion not found');
    $st = $pdo->prepare('SELECT r.rating, r.comment, r.created_at, u.full_name AS client_name
                         FROM reviews r JOIN users u ON u.id = r.client_id
                         WHERE r.companion_id = ? ORDER BY r.created_at DESC LIMIT 30');
    $st->execute([$m[1]]);
    respond(200, ['companion' => formatCompanion($c), 'reviews' => $st->fetchAll()]);
}

if ($method === 'PUT' && $path === '/companions/me') {
    $u = authUser($pdo);
    if ($u['role'] !== 'companion') fail(403, 'Companion accounts only');
    $headline = trim((string)($body['headline'] ?? ''));
    $bio  = trim((string)($body['bio'] ?? ''));
    $city = trim((string)($body['city'] ?? ''));
    $rate = (float)($body['hourly_rate'] ?? 0);
    if ($headline === '' || $bio === '' || $city === '' || $rate <= 0) fail(422, 'Headline, bio, city and hourly_rate required');
    $pdo->prepare('INSERT INTO companion_profiles (user_id, headline, bio, city, hourly_rate, activities, languages, is_available)
                   VALUES (?, ?, ?, ?, ?, ?::text[], ?::text[], ?)
                   ON CONFLICT (user_id) DO UPDATE SET headline = EXCLUDED.headline, bio = EXCLUDED.bio,
                   city = EXCLUDED.city, hourly_rate = EXCLUDED.hourly_rate, activities = EXCLUDED.activities,
                   languages = EXCLUDED.languages, is_available = EXCLUDED.is_available')
        ->execute([$u['id'], $headline, $bio, $city, $rate,
                   toPgArray((array)($body['activities'] ?? [])), toPgArray((array)($body['languages'] ?? [])),
                   (($body['is_available'] ?? true) ? 'true' : 'false')]);
    respond(200, ['ok' => true]);
}

// ---------- BOOKINGS ----------
if ($method === 'POST' && $path === '/bookings') {
    $u = authUser($pdo);
    if ($u['role'] !== 'client') fail(403, 'Only clients can request bookings');
    $cid   = (int)($body['companion_id'] ?? 0);
    $hours = (float)($body['duration_hours'] ?? 0);
    $start = strtotime((string)($body['start_time'] ?? ''));
    $activity = trim((string)($body['activity'] ?? ''));
    $place = trim((string)($body['meeting_place'] ?? ''));
    if (!$cid || $hours < 1 || $hours > 12 || !$start || $activity === '' || $place === '')
        fail(422, 'companion_id, duration_hours (1-12), start_time, activity and meeting_place required');
    if ($start < time() + 3600) fail(422, 'Start time must be at least 1 hour from now');
    $st = $pdo->prepare('SELECT hourly_rate, is_available FROM companion_profiles WHERE user_id = ?');
    $st->execute([$cid]);
    $cp = $st->fetch();
    if (!$cp || !$cp['is_available']) fail(404, 'Companion not available');

    // reject overlap with an accepted booking
    $end = $start + (int)($hours * 3600);
    $st = $pdo->prepare("SELECT 1 FROM bookings WHERE companion_id = ? AND status = 'accepted'
                         AND start_time < to_timestamp(?) AND start_time + (duration_hours || ' hours')::interval > to_timestamp(?)");
    $st->execute([$cid, $end, $start]);
    if ($st->fetch()) fail(409, 'Companion already booked for that time');

    $total = round((float)$cp['hourly_rate'] * $hours, 2);
    $st = $pdo->prepare('INSERT INTO bookings (client_id, companion_id, start_time, duration_hours, activity, meeting_place, notes, total_amount)
                         VALUES (?, ?, to_timestamp(?), ?, ?, ?, ?, ?) RETURNING id');
    $st->execute([$u['id'], $cid, $start, $hours, $activity, $place, $body['notes'] ?? null, $total]);
    respond(201, ['booking_id' => (int)$st->fetch()['id'], 'total_amount' => $total, 'status' => 'pending']);
}

if ($method === 'GET' && $path === '/bookings') {
    $u = authUser($pdo);
    $col = $u['role'] === 'companion' ? 'b.companion_id' : 'b.client_id';
    $other = $u['role'] === 'companion' ? 'b.client_id' : 'b.companion_id';
    $st = $pdo->prepare("SELECT b.*, o.full_name AS other_name,
                         EXISTS (SELECT 1 FROM reviews r WHERE r.booking_id = b.id) AS reviewed
                         FROM bookings b JOIN users o ON o.id = $other
                         WHERE $col = ? ORDER BY b.start_time DESC LIMIT 100");
    $st->execute([$u['id']]);
    respond(200, ['bookings' => $st->fetchAll()]);
}

if ($method === 'POST' && preg_match('#^/bookings/(\d+)/(accept|decline|cancel|complete)$#', $path, $m)) {
    $u = authUser($pdo);
    $st = $pdo->prepare('SELECT * FROM bookings WHERE id = ?');
    $st->execute([$m[1]]);
    $b = $st->fetch();
    if (!$b) fail(404, 'Booking not found');
    $isCompanion = (int)$b['companion_id'] === (int)$u['id'];
    $isClient    = (int)$b['client_id'] === (int)$u['id'];
    if (!$isCompanion && !$isClient) fail(403, 'Not your booking');

    $action = $m[2];
    $new = null;
    if ($action === 'accept'   && $isCompanion && $b['status'] === 'pending')  $new = 'accepted';
    if ($action === 'decline'  && $isCompanion && $b['status'] === 'pending')  $new = 'declined';
    if ($action === 'cancel'   && in_array($b['status'], ['pending', 'accepted'], true)) $new = 'cancelled';
    if ($action === 'complete' && $isClient && $b['status'] === 'accepted' && strtotime($b['start_time']) < time()) $new = 'completed';
    if (!$new) fail(409, "Cannot $action a booking that is {$b['status']}");
    $pdo->prepare('UPDATE bookings SET status = ?, updated_at = NOW() WHERE id = ?')->execute([$new, $b['id']]);
    respond(200, ['status' => $new]);
}

// ---------- REVIEWS ----------
if ($method === 'POST' && $path === '/reviews') {
    $u = authUser($pdo);
    $bid = (int)($body['booking_id'] ?? 0);
    $rating = (int)($body['rating'] ?? 0);
    if ($rating < 1 || $rating > 5) fail(422, 'Rating must be 1-5');
    $st = $pdo->prepare('SELECT * FROM bookings WHERE id = ? AND client_id = ?');
    $st->execute([$bid, $u['id']]);
    $b = $st->fetch();
    if (!$b) fail(404, 'Booking not found');
    if ($b['status'] !== 'completed') fail(409, 'You can only rate completed bookings');
    $st = $pdo->prepare('SELECT 1 FROM reviews WHERE booking_id = ?');
    $st->execute([$bid]);
    if ($st->fetch()) fail(409, 'Already reviewed');
    $pdo->prepare('INSERT INTO reviews (booking_id, client_id, companion_id, rating, comment) VALUES (?, ?, ?, ?, ?)')
        ->execute([$bid, $u['id'], $b['companion_id'], $rating, trim((string)($body['comment'] ?? '')) ?: null]);
    refreshRating($pdo, (int)$b['companion_id']);
    respond(201, ['ok' => true]);
}

// ---------- MESSAGES (per booking) ----------
if (preg_match('#^/bookings/(\d+)/messages$#', $path, $m)) {
    $u = authUser($pdo);
    $st = $pdo->prepare('SELECT * FROM bookings WHERE id = ?');
    $st->execute([$m[1]]);
    $b = $st->fetch();
    if (!$b || !in_array((int)$u['id'], [(int)$b['client_id'], (int)$b['companion_id']], true)) fail(404, 'Booking not found');
    if ($method === 'GET') {
        $st = $pdo->prepare('SELECT id, sender_id, body, created_at FROM messages WHERE booking_id = ? ORDER BY id');
        $st->execute([$m[1]]);
        respond(200, ['messages' => $st->fetchAll()]);
    }
    if ($method === 'POST') {
        $text = trim((string)($body['body'] ?? ''));
        if ($text === '' || strlen($text) > 2000) fail(422, 'Message must be 1-2000 characters');
        $pdo->prepare('INSERT INTO messages (booking_id, sender_id, body) VALUES (?, ?, ?)')->execute([$m[1], $u['id'], $text]);
        respond(201, ['ok' => true]);
    }
}

// ---------- SAFETY ----------
if ($method === 'POST' && $path === '/reports') {
    $u = authUser($pdo);
    $reported = (int)($body['reported_id'] ?? 0);
    $reason = trim((string)($body['reason'] ?? ''));
    if (!$reported || $reason === '') fail(422, 'reported_id and reason required');
    $pdo->prepare('INSERT INTO reports (reporter_id, reported_id, booking_id, reason) VALUES (?, ?, ?, ?)')
        ->execute([$u['id'], $reported, $body['booking_id'] ?? null, $reason]);
    respond(201, ['ok' => true]);
}

// ---------- ADMIN ----------
if ($method === 'POST' && preg_match('#^/admin/users/(\d+)/(verify|suspend)$#', $path, $m)) {
    $u = authUser($pdo);
    if ($u['role'] !== 'admin') fail(403, 'Admins only');
    $col = $m[2] === 'verify' ? 'is_verified' : 'is_suspended';
    $pdo->prepare("UPDATE users SET $col = TRUE WHERE id = ?")->execute([$m[1]]);
    respond(200, ['ok' => true]);
}

fail(404, 'Not found');
