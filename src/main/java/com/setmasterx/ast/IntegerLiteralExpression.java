package com.setmasterx.ast;

public record IntegerLiteralExpression(int value, int line, int column) implements ExpressionNode {
}

