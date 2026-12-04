package com.ranny.fotografia.galeria.model;

import java.util.Locale;

public enum MidiaTipo {
    FOTO,
    VIDEO;

    public String valor() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static MidiaTipo de(String valor) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        try {
            return valueOf(valor.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
