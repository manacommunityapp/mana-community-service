-- V797: Align app_user date_of_birth and gender nullability for standalone personal signup
ALTER TABLE IF EXISTS manacommunity.app_user
    ALTER COLUMN date_of_birth DROP NOT NULL,
    ALTER COLUMN gender DROP NOT NULL;
