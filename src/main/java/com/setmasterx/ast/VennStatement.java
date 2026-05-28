package com.setmasterx.ast;

import java.util.List;

public record VennStatement(List<ExpressionNode> arguments, int line, int column) implements StatementNode {
}

