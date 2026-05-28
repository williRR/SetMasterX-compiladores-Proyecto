package com.setmasterx.ast;

public record AssignmentStatement(String name, ExpressionNode value, int line, int column) implements StatementNode {
}

