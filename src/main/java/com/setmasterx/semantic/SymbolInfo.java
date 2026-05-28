package com.setmasterx.semantic;

import com.setmasterx.ast.DeclKind;

public record SymbolInfo(String name, SemanticType type, DeclKind declarationKind, int line, int column) {
}

