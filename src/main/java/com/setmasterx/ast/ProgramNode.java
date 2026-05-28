package com.setmasterx.ast;

import java.util.List;

public record ProgramNode(String programName, List<StatementNode> statements, int line, int column) implements Node {
}

