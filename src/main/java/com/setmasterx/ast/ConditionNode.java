package com.setmasterx.ast;

public record ConditionNode(ExpressionNode left, ComparatorOperator operator, ExpressionNode right, int line, int column) implements Node {
}

