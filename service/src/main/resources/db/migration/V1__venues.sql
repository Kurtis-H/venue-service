-- No CHECK on capacity: the service is the only guard, which is what lets the planted
-- zero-capacity bug reach the database, as a real off-by-one would.
CREATE TABLE venues (
    id       BIGSERIAL    PRIMARY KEY,
    name     VARCHAR(120) NOT NULL,
    city     VARCHAR(80)  NOT NULL,
    capacity INTEGER      NOT NULL,
    version  BIGINT       NOT NULL DEFAULT 0
);

CREATE INDEX venues_city_lower ON venues (lower(city));
