package com.setmasterx.ast;

public record ForEachStatement(String iteratorName, String setName, StatementNode body, int line, int column) implements StatementNode {
}

