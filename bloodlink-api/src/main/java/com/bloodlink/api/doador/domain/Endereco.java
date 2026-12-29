package com.bloodlink.api.doador.domain;

/** Endereço do doador; CEP só com os 8 dígitos. */
public record Endereco(String cep, String logradouro, String numero, String complemento, String bairro) {
}
