-- Professional network feed: posts by residents of a society, with likes.
CREATE TABLE IF NOT EXISTS cpn_post (
    id              BIGSERIAL     PRIMARY KEY,
    community_id    BIGINT        NOT NULL,
    author_user_id  BIGINT        NOT NULL,
    author_name     VARCHAR(150)  NOT NULL,
    author_headline VARCHAR(200),
    author_flat     VARCHAR(60),
    post_type       VARCHAR(20)   NOT NULL,
    content         VARCHAR(2000) NOT NULL,
    hashtags        VARCHAR(300),
    deleted         BOOLEAN       NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMP     NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_cpn_post_community ON cpn_post(community_id, created_at);

CREATE TABLE IF NOT EXISTS cpn_post_like (
    post_id     BIGINT    NOT NULL REFERENCES cpn_post(id) ON DELETE CASCADE,
    user_id     BIGINT    NOT NULL,
    created_at  TIMESTAMP NOT NULL DEFAULT NOW(),
    PRIMARY KEY (post_id, user_id)
);
