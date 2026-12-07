<?php
// Dev-only router for `php -S localhost:8000 -t . dev-router.php`
$path = parse_url($_SERVER['REQUEST_URI'], PHP_URL_PATH);
if (str_starts_with($path, '/api')) {
    require __DIR__ . '/api/index.php';
    return true;
}
$file = __DIR__ . '/public' . ($path === '/' ? '/index.html' : $path);
if (is_file($file)) {
    $types = ['css' => 'text/css', 'js' => 'application/javascript', 'html' => 'text/html'];
    $ext = pathinfo($file, PATHINFO_EXTENSION);
    header('Content-Type: ' . ($types[$ext] ?? 'application/octet-stream'));
    readfile($file);
    return true;
}
http_response_code(404);
echo 'Not found';
