package com.setmasterx.semantic;

import com.setmasterx.ast.AssignmentStatement;
import com.setmasterx.ast.BinaryExpression;
import com.setmasterx.ast.BinaryOperator;
import com.setmasterx.ast.BlockStatement;
import com.setmasterx.ast.CharacterLiteralExpression;
import com.setmasterx.ast.ComparatorOperator;
import com.setmasterx.ast.ConditionNode;
import com.setmasterx.ast.DeclKind;
import com.setmasterx.ast.DeclarationStatement;
import com.setmasterx.ast.ExpressionNode;
import com.setmasterx.ast.ExpressionStatement;
import com.setmasterx.ast.ForEachStatement;
import com.setmasterx.ast.IdentifierExpression;
import com.setmasterx.ast.IfStatement;
import com.setmasterx.ast.IntegerLiteralExpression;
import com.setmasterx.ast.ProgramNode;
import com.setmasterx.ast.SetLiteralExpression;
import com.setmasterx.ast.StatementNode;
import com.setmasterx.ast.VennStatement;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SemanticAnalyzer {
    private final List<SemanticError> errors = new ArrayList<>();
    private final Deque<Map<String, SymbolInfo>> scopes = new ArrayDeque<>();

    public List<SemanticError> analyze(ProgramNode program) {
        errors.clear();
        scopes.clear();
        enterScope();

        for (StatementNode statement : program.statements()) {
            analyzeStatement(statement);
        }

        exitScope();
        return List.copyOf(errors);
    }

    private void analyzeStatement(StatementNode statement) {
        if (statement instanceof DeclarationStatement declaration) {
            analyzeDeclaration(declaration);
            return;
        }
        if (statement instanceof AssignmentStatement assignment) {
            analyzeAssignment(assignment);
            return;
        }
        if (statement instanceof IfStatement ifStatement) {
            analyzeIf(ifStatement);
            return;
        }
        if (statement instanceof ForEachStatement forEach) {
            analyzeForEach(forEach);
            return;
        }
        if (statement instanceof VennStatement venn) {
            analyzeVenn(venn);
            return;
        }
        if (statement instanceof ExpressionStatement expressionStatement) {
            inferType(expressionStatement.expression());
            return;
        }
        if (statement instanceof BlockStatement block) {
            analyzeBlock(block);
        }
    }

    private void analyzeDeclaration(DeclarationStatement declaration) {
        if (isDeclaredInCurrentScope(declaration.name())) {
            addError("La variable '" + declaration.name() + "' ya fue declarada en este ambito.", declaration.line(), declaration.column());
            return;
        }

        SemanticType declaredType = mapDeclKindToType(declaration.kind());
        SemanticType valueType = inferType(declaration.value());

        if (!isAssignable(declaredType, valueType)) {
            addError("No se puede asignar un valor de tipo " + valueType + " a una declaracion de tipo " + declaredType + ".", declaration.line(), declaration.column());
        }

        declareSymbol(declaration.name(), declaredType, declaration.kind(), declaration.line(), declaration.column());
    }

    private void analyzeAssignment(AssignmentStatement assignment) {
        SymbolInfo symbol = resolveSymbol(assignment.name());
        if (symbol == null) {
            addError("La variable '" + assignment.name() + "' no ha sido declarada.", assignment.line(), assignment.column());
            inferType(assignment.value());
            return;
        }

        SemanticType valueType = inferType(assignment.value());
        if (!isAssignable(symbol.type(), valueType)) {
            addError("No se puede asignar un valor de tipo " + valueType + " a la variable '" + assignment.name() + "' de tipo " + symbol.type() + ".", assignment.line(), assignment.column());
        }
    }

    private void analyzeIf(IfStatement ifStatement) {
        analyzeCondition(ifStatement.condition());
        analyzeStatement(ifStatement.body());
    }

    private void analyzeForEach(ForEachStatement forEach) {
        SymbolInfo setSymbol = resolveSymbol(forEach.setName());
        if (setSymbol == null) {
            addError("La coleccion '" + forEach.setName() + "' no ha sido declarada.", forEach.line(), forEach.column());
        } else if (setSymbol.type() != SemanticType.SET) {
            addError("PARA_CADA solo puede iterar sobre conjuntos.", forEach.line(), forEach.column());
        }

        enterScope();
        declareSymbol(forEach.iteratorName(), SemanticType.UNKNOWN, DeclKind.CONJUNTO, forEach.line(), forEach.column());
        analyzeStatement(forEach.body());
        exitScope();
    }

    private void analyzeVenn(VennStatement venn) {
        for (ExpressionNode arg : venn.arguments()) {
            SemanticType type = inferType(arg);
            if (type != SemanticType.SET && type != SemanticType.UNKNOWN) {
                addError("VENN solo acepta expresiones de tipo conjunto.", arg.line(), arg.column());
            }
        }
    }

    private void analyzeBlock(BlockStatement block) {
        enterScope();
        for (StatementNode statement : block.statements()) {
            analyzeStatement(statement);
        }
        exitScope();
    }

    private void analyzeCondition(ConditionNode condition) {
        SemanticType leftType = inferType(condition.left());
        SemanticType rightType = inferType(condition.right());

        if (condition.operator() == ComparatorOperator.IGUALDAD) {
            if (!areComparable(leftType, rightType)) {
                addError("El comparador '==' requiere operandos compatibles.", condition.line(), condition.column());
            }
            return;
        }

        if (condition.operator() == ComparatorOperator.CONTENCION) {
            if (leftType != SemanticType.SET || rightType != SemanticType.SET) {
                addError("El comparador '⊆' requiere conjunto ⊆ conjunto.", condition.line(), condition.column());
            }
            return;
        }

        if (condition.operator() == ComparatorOperator.PERTENENCIA) {
            if (rightType != SemanticType.SET) {
                addError("El comparador '∈' requiere que el lado derecho sea un conjunto.", condition.line(), condition.column());
            }
            if (leftType == SemanticType.SET) {
                addError("El comparador '∈' requiere que el lado izquierdo sea un elemento, no un conjunto.", condition.line(), condition.column());
            }
        }
    }

    private SemanticType inferType(ExpressionNode expression) {
        if (expression instanceof IdentifierExpression identifier) {
            SymbolInfo symbol = resolveSymbol(identifier.name());
            if (symbol == null) {
                addError("La variable '" + identifier.name() + "' no ha sido declarada.", identifier.line(), identifier.column());
                return SemanticType.UNKNOWN;
            }
            return symbol.type();
        }

        if (expression instanceof IntegerLiteralExpression) {
            return SemanticType.INTEGER;
        }

        if (expression instanceof CharacterLiteralExpression) {
            return SemanticType.CHARACTER;
        }

        if (expression instanceof SetLiteralExpression setLiteral) {
            for (ExpressionNode element : setLiteral.elements()) {
                SemanticType elementType = inferType(element);
                if (elementType == SemanticType.SET) {
                    addError("No se permite un conjunto como elemento interno de otro conjunto literal.", element.line(), element.column());
                }
            }
            return SemanticType.SET;
        }

        if (expression instanceof BinaryExpression binary) {
            SemanticType leftType = inferType(binary.left());
            SemanticType rightType = inferType(binary.right());

            if (binary.operator() == BinaryOperator.UNION
                    || binary.operator() == BinaryOperator.INTERSECCION
                    || binary.operator() == BinaryOperator.DIFERENCIA
                    || binary.operator() == BinaryOperator.DIFERENCIA_SIMETRICA) {
                if (leftType != SemanticType.SET || rightType != SemanticType.SET) {
                    addError("Los operadores de conjuntos requieren dos operandos de tipo conjunto.", binary.line(), binary.column());
                    return SemanticType.UNKNOWN;
                }
                return SemanticType.SET;
            }
        }

        return SemanticType.UNKNOWN;
    }

    private SemanticType mapDeclKindToType(DeclKind kind) {
        return switch (kind) {
            case UNIVERSO, CONJUNTO -> SemanticType.SET;
            case ENTERO -> SemanticType.INTEGER;
        };
    }

    private boolean isAssignable(SemanticType targetType, SemanticType sourceType) {
        return sourceType == SemanticType.UNKNOWN || targetType == sourceType;
    }

    private boolean areComparable(SemanticType a, SemanticType b) {
        return a == SemanticType.UNKNOWN || b == SemanticType.UNKNOWN || a == b;
    }

    private void enterScope() {
        scopes.push(new HashMap<>());
    }

    private void exitScope() {
        scopes.pop();
    }

    private boolean isDeclaredInCurrentScope(String name) {
        return scopes.peek().containsKey(name);
    }

    private void declareSymbol(String name, SemanticType type, DeclKind kind, int line, int column) {
        scopes.peek().put(name, new SymbolInfo(name, type, kind, line, column));
    }

    private SymbolInfo resolveSymbol(String name) {
        for (Map<String, SymbolInfo> scope : scopes) {
            if (scope.containsKey(name)) {
                return scope.get(name);
            }
        }
        return null;
    }

    private void addError(String message, int line, int column) {
        errors.add(new SemanticError(message, line, column));
    }
}

