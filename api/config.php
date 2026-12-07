<?php
// Copy values via environment variables in production.
return [
    'db_dsn'   => getenv('DB_DSN')  ?: 'pgsql:host=localhost;port=5432;dbname=companionlink',
    'db_user'  => getenv('DB_USER') ?: 'postgres',
    'db_pass'  => getenv('DB_PASS') ?: 'postgres',
    'token_ttl_days' => 30,
    'allowed_origin' => getenv('ALLOWED_ORIGIN') ?: '*',
];
