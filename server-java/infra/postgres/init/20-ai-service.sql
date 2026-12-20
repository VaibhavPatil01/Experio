-- ai-service owns its own database (chat sessions and messages). Like notification-service, it shares
-- nothing with core-service at the database level: posts and profiles reach it only through Kafka events.
-- Local development only (the password is not a secret).
CREATE ROLE experio_ai LOGIN PASSWORD 'experio_dev';
CREATE DATABASE experio_ai OWNER experio_ai;
