package com.setmasterx.ast;

public record IfStatement(ConditionNode condition, StatementNode body, int line, int column) implements StatementNode {
}

