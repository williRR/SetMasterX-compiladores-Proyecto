package com.setmasterx.semantic;

public record SemanticError(String message, int line, int column) {
    @Override
    public String toString() {
        return "Error semantico en linea " + line + ", columna " + column + ": " + message;
    }
}

