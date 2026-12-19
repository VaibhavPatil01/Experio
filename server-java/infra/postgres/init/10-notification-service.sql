-- notification-service owns its own database. core-service's role cannot read it and vice versa:
-- the only way data moves between the two services is through Kafka events.
-- Local development only (the password is not a secret).
CREATE ROLE experio_notification LOGIN PASSWORD 'experio_dev';
CREATE DATABASE experio_notification OWNER experio_notification;
