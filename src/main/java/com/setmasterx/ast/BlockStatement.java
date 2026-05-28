package com.setmasterx.ast;

import java.util.List;

public record BlockStatement(List<StatementNode> statements, int line, int column) implements StatementNode {
}

