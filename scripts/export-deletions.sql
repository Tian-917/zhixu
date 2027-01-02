-- Export via mysql --batch --raw --skip-column-names. Protect like the backup.
SELECT user_id, scope, IFNULL(resource_id,0), request_key, HEX(receipt_token_digest), created_at, expires_at
FROM deletion_request ORDER BY id;
