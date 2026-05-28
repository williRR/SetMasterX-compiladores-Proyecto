package com.setmasterx.ast;

public record BinaryExpression(ExpressionNode left, BinaryOperator operator, ExpressionNode right, int line, int column) implements ExpressionNode {
}

