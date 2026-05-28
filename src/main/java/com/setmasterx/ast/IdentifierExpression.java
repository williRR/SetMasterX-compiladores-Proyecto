package com.setmasterx.ast;

public record IdentifierExpression(String name, int line, int column) implements ExpressionNode {
}

