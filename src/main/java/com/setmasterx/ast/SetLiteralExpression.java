package com.setmasterx.ast;

import java.util.List;

public record SetLiteralExpression(List<ExpressionNode> elements, int line, int column) implements ExpressionNode {
}

