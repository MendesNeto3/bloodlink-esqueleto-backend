package com.bloodlink.api.doador.application.port.out;

import java.math.BigDecimal;
import java.util.UUID;

public record AtualizarPerfilDoadorCommand(UUID doadorId, String telefone, String cidade, String uf,
                                           BigDecimal pesoKg, String cep, String logradouro, String numero,
                                           String complemento, String bairro) {

    public AtualizarPerfilDoadorCommand(UUID doadorId, String telefone, String cidade, String uf,
                                        BigDecimal pesoKg) {
        this(doadorId, telefone, cidade, uf, pesoKg, null, null, null, null, null);
    }

    @Override
    public String toString() {
        return "AtualizarPerfilDoadorCommand[doadorId=" + doadorId + "]";
    }
}

