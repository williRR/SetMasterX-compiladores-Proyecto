package com.setmasterx.ast;

public record CharacterLiteralExpression(char value, int line, int column) implements ExpressionNode {
}

