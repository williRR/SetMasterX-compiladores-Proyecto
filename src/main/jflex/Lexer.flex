package com.setmasterx;

import java_cup.runtime.Symbol;

%%

%public
%class Lexer
%unicode
%line
%column
%cup

%{
    private boolean traceEnabled = true;
    private final java.util.List<LexicalError> lexicalErrors = new java.util.ArrayList<>();

    public void setTraceEnabled(boolean traceEnabled) {
        this.traceEnabled = traceEnabled;
    }

    public java.util.List<LexicalError> getLexicalErrors() {
        return java.util.List.copyOf(lexicalErrors);
    }

    private String tokenName(int symCode) {
        return switch (symCode) {
            case sym.SET_START -> "SET_START";
            case sym.SET_END -> "SET_END";
            case sym.INICIO -> "INICIO";
            case sym.FIN -> "FIN";
            case sym.SI -> "SI";
            case sym.ENTONCES -> "ENTONCES";
            case sym.PARA_CADA -> "PARA_CADA";
            case sym.EN -> "EN";
            case sym.VENN -> "VENN";
            case sym.UNIVERSO -> "UNIVERSO";
            case sym.CONJUNTO -> "CONJUNTO";
            case sym.TIPO_ENTERO -> "TIPO_ENTERO";
            case sym.UNION -> "UNION";
            case sym.INTERSECCION -> "INTERSECCION";
            case sym.DIFERENCIA -> "DIFERENCIA";
            case sym.DIFERENCIA_SIMETRICA -> "DIFERENCIA_SIMETRICA";
            case sym.CONTENCION -> "CONTENCION";
            case sym.PERTENENCIA -> "PERTENENCIA";
            case sym.IGUALDAD -> "IGUALDAD";
            case sym.ASIGNACION -> "ASIGNACION";
            case sym.LLAVE_ABRE -> "LLAVE_ABRE";
            case sym.LLAVE_CIERRA -> "LLAVE_CIERRA";
            case sym.PAREN_ABRE -> "PAREN_ABRE";
            case sym.PAREN_CIERRA -> "PAREN_CIERRA";
            case sym.COMA -> "COMA";
            case sym.IDENTIFICADOR -> "IDENTIFICADOR";
            case sym.ENTERO -> "ENTERO";
            case sym.CARACTER -> "CARACTER";
            default -> "TOKEN_" + symCode;
        };
    }

    private String escapeLexeme(String lexeme) {
        return lexeme
            .replace("\\", "\\\\")
            .replace("\r", "\\r")
            .replace("\n", "\\n")
            .replace("\t", "\\t");
    }

    private void printToken(int symCode) {
        if (!traceEnabled) {
            return;
        }
        System.out.printf(
            "[LEXICO] %-20s lexema='%s' linea=%d columna=%d%n",
            tokenName(symCode),
            escapeLexeme(yytext()),
            yyline + 1,
            yycolumn + 1
        );
    }

    private void printComment() {
        if (!traceEnabled) {
            return;
        }
        System.out.printf(
            "[LEXICO] %-20s lexema='%s' linea=%d columna=%d%n",
            "COMENTARIO",
            escapeLexeme(yytext()),
            yyline + 1,
            yycolumn + 1
        );
    }

    private void reportLexicalError() {
        int line = yyline + 1;
        int column = yycolumn + 1;
        String symbol = yytext();
        lexicalErrors.add(new LexicalError(symbol, line, column));
        if (traceEnabled) {
            System.err.printf(
                "[LEXICO][ERROR] caracter no valido '%s' linea=%d columna=%d%n",
                escapeLexeme(symbol),
                line,
                column
            );
        }
    }

    private Symbol symbol(int symCode) {
        printToken(symCode);
        return new Symbol(symCode, yyline + 1, yycolumn + 1, yytext());
     }
    private Symbol symbol(int symCode, Object value) {
        printToken(symCode);
        return new Symbol(symCode, yyline + 1, yycolumn + 1, value);
     }
%}

%eofval{
    return null;
%eofval}

Letra         = [A-Za-zÁÉÍÓÚáéíóúÑñ]
Digito        = [0-9]
Identificador = {Letra}({Letra}|{Digito}|_)*
Numero        = {Digito}+
Espacios      = [ \t\r\n\f]+

%%

{Espacios}                { /* ignorar */ }

// Comentarios
"//".*                    { printComment(); /* ignorar */ }
[/][*][^*]*[*]+([^/*][^*]*[*]+)*[/]   { printComment(); /* ignorar */ }

// Tokens de estructura
"SET_START"               { return symbol(sym.SET_START); }
"SET_END"                 { return symbol(sym.SET_END); }
"INICIO"                  { return symbol(sym.INICIO); }
"FIN"                     { return symbol(sym.FIN); }
"SI"                      { return symbol(sym.SI); }
"ENTONCES"                { return symbol(sym.ENTONCES); }
"PARA_CADA"               { return symbol(sym.PARA_CADA); }
"EN"                      { return symbol(sym.EN); }
"VENN"                    { return symbol(sym.VENN); }
"UNIVERSO"                { return symbol(sym.UNIVERSO); }
"CONJUNTO"                { return symbol(sym.CONJUNTO); }
"ENTERO"                  { return symbol(sym.TIPO_ENTERO); }

// Operadores de conjuntos
"U"                       { return symbol(sym.UNION); }
"\u2229"                  { return symbol(sym.INTERSECCION); } // ∩
"-"                       { return symbol(sym.DIFERENCIA); }
"\u2206"                  { return symbol(sym.DIFERENCIA_SIMETRICA); } // ∆
"\u0394"                  { return symbol(sym.DIFERENCIA_SIMETRICA); } // Δ

// Operadores relacionales y símbolos
"\u2286"                  { return symbol(sym.CONTENCION); } // ⊆
"⊆"                       { return symbol(sym.CONTENCION); }
"\u2208"                  { return symbol(sym.PERTENENCIA); } // ∈
"∈"                       { return symbol(sym.PERTENENCIA); }
"=="                      { return symbol(sym.IGUALDAD); }
"="                       { return symbol(sym.ASIGNACION); }
"{"                       { return symbol(sym.LLAVE_ABRE); }
"}"                       { return symbol(sym.LLAVE_CIERRA); }
"("                       { return symbol(sym.PAREN_ABRE); }
")"                       { return symbol(sym.PAREN_CIERRA); }
","                       { return symbol(sym.COMA); }

// Literales
"'"[^'\n\r]"'"            { return symbol(sym.CARACTER, yytext().charAt(1)); }
{Numero}                  { return symbol(sym.ENTERO, Integer.parseInt(yytext())); }
{Identificador}           { return symbol(sym.IDENTIFICADOR); }

// Regla crítica de error (siempre al final)
[^] {
    reportLexicalError();
}
