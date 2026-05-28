package com.setmasterx.ast;

public record DeclarationStatement(DeclKind kind, String name, ExpressionNode value, int line, int column) implements StatementNode {
}

