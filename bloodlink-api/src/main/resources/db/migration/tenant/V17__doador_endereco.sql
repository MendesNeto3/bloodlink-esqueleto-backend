ALTER TABLE doador
    ADD COLUMN cep         VARCHAR(8),
    ADD COLUMN logradouro  VARCHAR(120),
    ADD COLUMN numero      VARCHAR(10),
    ADD COLUMN complemento VARCHAR(60),
    ADD COLUMN bairro      VARCHAR(80),
    ADD CONSTRAINT ck_doador_cep CHECK (cep IS NULL OR cep ~ '^[0-9]{8}$');
