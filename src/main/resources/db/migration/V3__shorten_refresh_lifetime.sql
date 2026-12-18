-- nexxo-fp: 7c05948f
-- Existing expiry is login + 168 hours. Keep the original login time.
UPDATE refresh_tokens SET expires_at = expires_at - INTERVAL '160 hours';
