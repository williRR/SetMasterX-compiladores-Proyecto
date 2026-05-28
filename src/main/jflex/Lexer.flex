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
    private Symbol symbol(int symCode) {
        return new Symbol(symCode, yyline + 1, yycolumn + 1, yytext());
     }
    private Symbol symbol(int symCode, Object value) {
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
"//".*                    { /* ignorar */ }
[/][*][^*]*[*]+([^/*][^*]*[*]+)*[/]   { /* ignorar */ }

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
    throw new RuntimeException(
        "Carácter no válido '" + yytext() + "' en línea " + (yyline + 1) + ", columna " + (yycolumn + 1)
    );
}
