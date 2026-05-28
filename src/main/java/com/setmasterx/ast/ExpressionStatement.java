package com.setmasterx.ast;

public record ExpressionStatement(ExpressionNode expression, int line, int column) implements StatementNode {
}

