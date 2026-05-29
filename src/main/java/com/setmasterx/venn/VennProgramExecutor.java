package com.setmasterx.venn;

import com.setmasterx.ast.AssignmentStatement;
import com.setmasterx.ast.BinaryExpression;
import com.setmasterx.ast.BinaryOperator;
import com.setmasterx.ast.BlockStatement;
import com.setmasterx.ast.CharacterLiteralExpression;
import com.setmasterx.ast.ConditionNode;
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

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public final class VennProgramExecutor {
    private static final DateTimeFormatter FILE_TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final String TEMPLATE_RESOURCE = "/com/setmasterx/venn/venn-template.html";
    private static final String DEFAULT_PROGRAM_NAME = "programa";
    private static final String LIMITED_NOTE = "(Nota: esta vista local soporta hasta 3 conjuntos; la expresión evaluada se ajustó automáticamente.)";

    private final Deque<Map<String, Object>> scopes = new ArrayDeque<>();
    private final VennHtmlWriter htmlWriter = new VennHtmlWriter();
    private String currentProgramName = DEFAULT_PROGRAM_NAME;
    private int vennSequence = 0;

    public List<URI> execute(ProgramNode program) {
        Objects.requireNonNull(program, "program");
        this.currentProgramName = sanitizeName(program.programName());
        this.vennSequence = 0;
        scopes.clear();
        enterScope();

        List<URI> generated = new ArrayList<>();
        try {
            for (StatementNode statement : program.statements()) {
                executeStatement(statement, generated);
            }
        } finally {
            scopes.clear();
        }
        return List.copyOf(generated);
    }

    private void executeStatement(StatementNode statement, List<URI> generated) {
        if (statement instanceof DeclarationStatement declaration) {
            Object value = evaluateExpression(declaration.value());
            declareSymbol(declaration.name(), value);
            return;
        }

        if (statement instanceof AssignmentStatement assignment) {
            Object value = evaluateExpression(assignment.value());
            assignSymbol(assignment.name(), value);
            return;
        }

        if (statement instanceof IfStatement ifStatement) {
            if (evaluateCondition(ifStatement.condition())) {
                executeStatement(ifStatement.body(), generated);
            }
            return;
        }

        if (statement instanceof ForEachStatement forEach) {
            Object collection = resolveSymbol(forEach.setName());
            LinkedHashSet<String> set = requireSet(collection, "La coleccion '" + forEach.setName() + "' no es un conjunto valido para PARA_CADA.");

            enterScope();
            try {
                for (String element : set) {
                    currentScope().put(forEach.iteratorName(), element);
                    executeStatement(forEach.body(), generated);
                }
            } finally {
                exitScope();
            }
            return;
        }

        if (statement instanceof VennStatement venn) {
            VennDiagramSpec spec = buildVennSpec(venn);
            URI uri = htmlWriter.writeDiagram(spec, currentProgramName, ++vennSequence);
            generated.add(uri);
            System.out.println("Diagrama Venn generado: " + uri);
            return;
        }

        if (statement instanceof ExpressionStatement expressionStatement) {
            evaluateExpression(expressionStatement.expression());
            return;
        }

        if (statement instanceof BlockStatement block) {
            enterScope();
            try {
                for (StatementNode child : block.statements()) {
                    executeStatement(child, generated);
                }
            } finally {
                exitScope();
            }
        }
    }

    private VennDiagramSpec buildVennSpec(VennStatement venn) {
        List<ExpressionNode> args = venn.arguments();
        String captionBase = "Expresión visualizada: " + expressionToText(args.size() == 1 ? args.get(0) : null, args);
        if (args.size() == 1) {
            return buildDirectExpressionSpec(args.get(0));
        }

        List<String> labels = new ArrayList<>();
        List<LinkedHashSet<String>> values = new ArrayList<>();
        int shown = Math.min(args.size(), 3);
        for (int i = 0; i < shown; i++) {
            ExpressionNode expression = args.get(i);
            labels.add(shortLabelForExpression(expression, i + 1));
            values.add(renderableSet(evaluateExpression(expression)));
        }

        String note = args.size() > 3
                ? "(Nota: se muestran solo los primeros 3 argumentos de VENN.)"
                : "";

        String caption = captionBase + (note.isBlank() ? "" : " " + note);
        return new VennDiagramSpec(buildTitle(), caption, labels, values, note, Set.of());
    }

    private VennDiagramSpec buildDirectExpressionSpec(ExpressionNode expression) {
        String captionBase = "Expresión visualizada: " + expressionToText(expression);
        LinkedHashSet<String> referencedSets = collectReferencedSetNames(expression);
        LinkedHashSet<String> resultSet = renderableSet(evaluateExpression(expression));

        if (referencedSets.isEmpty()) {
            return new VennDiagramSpec(
                    buildTitle(),
                    captionBase,
                    List.of(shortLabelForExpression(expression, 1)),
                    List.of(resultSet),
                    "",
                    Set.of("single")
            );
        }

        if (referencedSets.size() > 3) {
            return new VennDiagramSpec(
                    buildTitle(),
                    captionBase + " " + LIMITED_NOTE,
                    List.of("Resultado"),
                    List.of(resultSet),
                    LIMITED_NOTE,
                    Set.of("single")
            );
        }

        List<String> labels = new ArrayList<>();
        List<LinkedHashSet<String>> values = new ArrayList<>();
        for (String setName : referencedSets) {
            Object value = resolveSymbol(setName);
            if (!(value instanceof Set<?> rawSet)) {
                throw new IllegalStateException("La variable '" + setName + "' no es un conjunto valido para VENN.");
            }
            labels.add(setName);
            values.add(normalizeSet(rawSet));
        }

        return new VennDiagramSpec(
                buildTitle(),
                captionBase,
                labels,
                values,
                "",
                highlightRegions(labels, values, resultSet)
        );
    }

    private Set<String> highlightRegions(List<String> labels, List<LinkedHashSet<String>> values, LinkedHashSet<String> resultSet) {
        if (labels.isEmpty()) {
            return Set.of();
        }

        if (labels.size() == 1) {
            return resultSet.isEmpty() ? Set.of() : Set.of("single");
        }

        Set<String> highlights = new LinkedHashSet<>();
        if (labels.size() == 2) {
            LinkedHashSet<String> a = values.get(0);
            LinkedHashSet<String> b = values.get(1);
            LinkedHashSet<String> onlyA = difference(a, b);
            LinkedHashSet<String> onlyB = difference(b, a);
            LinkedHashSet<String> both = intersection(a, b);
            if (overlaps(onlyA, resultSet)) highlights.add("aOnly");
            if (overlaps(both, resultSet)) highlights.add("both");
            if (overlaps(onlyB, resultSet)) highlights.add("bOnly");
            return highlights;
        }

        LinkedHashSet<String> a = values.get(0);
        LinkedHashSet<String> b = values.get(1);
        LinkedHashSet<String> c = values.get(2);
        LinkedHashSet<String> ab = intersection(a, b);
        LinkedHashSet<String> ac = intersection(a, c);
        LinkedHashSet<String> bc = intersection(b, c);
        LinkedHashSet<String> abc = intersection(ab, c);

        LinkedHashSet<String> onlyA = singletonsFrom(a, ab, ac, abc);
        LinkedHashSet<String> onlyB = singletonsFrom(b, ab, bc, abc);
        LinkedHashSet<String> onlyC = singletonsFrom(c, ac, bc, abc);
        LinkedHashSet<String> onlyAB = pairRegion(ab, abc);
        LinkedHashSet<String> onlyAC = pairRegion(ac, abc);
        LinkedHashSet<String> onlyBC = pairRegion(bc, abc);

        if (overlaps(onlyA, resultSet)) highlights.add("aOnly");
        if (overlaps(onlyB, resultSet)) highlights.add("bOnly");
        if (overlaps(onlyC, resultSet)) highlights.add("cOnly");
        if (overlaps(onlyAB, resultSet)) highlights.add("ab");
        if (overlaps(onlyAC, resultSet)) highlights.add("ac");
        if (overlaps(onlyBC, resultSet)) highlights.add("bc");
        if (overlaps(abc, resultSet)) highlights.add("abc");
        return highlights;
    }

    private boolean overlaps(Set<String> region, Set<String> resultSet) {
        for (String element : region) {
            if (resultSet.contains(element)) {
                return true;
            }
        }
        return false;
    }

    private LinkedHashSet<String> singletonsFrom(LinkedHashSet<String> base, LinkedHashSet<String> ab, LinkedHashSet<String> ac, LinkedHashSet<String> abc) {
        LinkedHashSet<String> result = new LinkedHashSet<>(base);
        result.removeAll(ab);
        result.removeAll(ac);
        result.removeAll(abc);
        return result;
    }

    private LinkedHashSet<String> pairRegion(LinkedHashSet<String> pair, LinkedHashSet<String> abc) {
        LinkedHashSet<String> result = new LinkedHashSet<>(pair);
        result.removeAll(abc);
        return result;
    }

    private String buildTitle() {
        return "Diagrama Venn - " + currentProgramName;
    }

    private void declareSymbol(String name, Object value) {
        currentScope().put(name, value);
    }

    private void assignSymbol(String name, Object value) {
        for (Map<String, Object> scope : scopes) {
            if (scope.containsKey(name)) {
                scope.put(name, value);
                return;
            }
        }
        currentScope().put(name, value);
    }

    private Object resolveSymbol(String name) {
        for (Map<String, Object> scope : scopes) {
            if (scope.containsKey(name)) {
                return scope.get(name);
            }
        }
        throw new IllegalStateException("La variable '" + name + "' no ha sido declarada en tiempo de ejecucion.");
    }

    private Object evaluateExpression(ExpressionNode expression) {
        if (expression instanceof IdentifierExpression identifier) {
            return resolveSymbol(identifier.name());
        }

        if (expression instanceof IntegerLiteralExpression integerLiteral) {
            return integerLiteral.value();
        }

        if (expression instanceof CharacterLiteralExpression characterLiteral) {
            return characterLiteral.value();
        }

        if (expression instanceof SetLiteralExpression setLiteral) {
            LinkedHashSet<String> result = new LinkedHashSet<>();
            for (ExpressionNode element : setLiteral.elements()) {
                Object value = evaluateExpression(element);
                if (value instanceof Set<?>) {
                    throw new IllegalStateException("No se permite un conjunto como elemento interno de otro conjunto literal.");
                }
                result.add(normalizeScalar(value));
            }
            return result;
        }

        if (expression instanceof BinaryExpression binary) {
            LinkedHashSet<String> left = requireSet(evaluateExpression(binary.left()), "El operando izquierdo debe ser un conjunto.");
            LinkedHashSet<String> right = requireSet(evaluateExpression(binary.right()), "El operando derecho debe ser un conjunto.");

            return switch (binary.operator()) {
                case UNION -> union(left, right);
                case INTERSECCION -> intersection(left, right);
                case DIFERENCIA -> difference(left, right);
                case DIFERENCIA_SIMETRICA -> symmetricDifference(left, right);
            };
        }

        throw new IllegalStateException("Tipo de expresion no soportado: " + expression.getClass().getSimpleName());
    }

    @SuppressWarnings("unused")
    private boolean evaluateCondition(ConditionNode condition) {
        Object left = evaluateExpression(condition.left());
        Object right = evaluateExpression(condition.right());

        return switch (condition.operator()) {
            case IGUALDAD -> compareEquality(left, right);
            case CONTENCION -> containsSet(requireSet(left, "El lado izquierdo de '⊆' debe ser un conjunto."),
                    requireSet(right, "El lado derecho de '⊆' debe ser un conjunto."));
            case PERTENENCIA -> containsElement(left, requireSet(right, "El lado derecho de '∈' debe ser un conjunto."));
        };
    }

    private boolean compareEquality(Object left, Object right) {
        if (left instanceof Set<?> leftSet && right instanceof Set<?> rightSet) {
            return normalizeSet(leftSet).equals(normalizeSet(rightSet));
        }
        return Objects.equals(normalizeScalar(left), normalizeScalar(right));
    }

    private boolean containsSet(LinkedHashSet<String> subset, LinkedHashSet<String> superset) {
        return superset.containsAll(subset);
    }

    private boolean containsElement(Object element, LinkedHashSet<String> set) {
        if (element instanceof Set<?>) {
            return false;
        }
        return set.contains(normalizeScalar(element));
    }

    private LinkedHashSet<String> requireSet(Object value, String message) {
        if (value instanceof Set<?> rawSet) {
            return normalizeSet(rawSet);
        }
        throw new IllegalStateException(message);
    }

    private LinkedHashSet<String> renderableSet(Object value) {
        if (value instanceof Set<?> rawSet) {
            return normalizeSet(rawSet);
        }
        LinkedHashSet<String> singleton = new LinkedHashSet<>();
        singleton.add(normalizeScalar(value));
        return singleton;
    }

    private LinkedHashSet<String> normalizeSet(Set<?> rawSet) {
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (Object element : rawSet) {
            if (element instanceof Set<?>) {
                throw new IllegalStateException("No se permite un conjunto como elemento interno de otro conjunto.");
            }
            normalized.add(normalizeScalar(element));
        }
        return normalized;
    }

    private String normalizeScalar(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Character character) {
            return String.valueOf(character);
        }
        if (value instanceof String string) {
            return string;
        }
        return String.valueOf(value);
    }

    private LinkedHashSet<String> union(Set<String> left, Set<String> right) {
        LinkedHashSet<String> result = new LinkedHashSet<>(left);
        result.addAll(right);
        return result;
    }

    private LinkedHashSet<String> intersection(Set<String> left, Set<String> right) {
        LinkedHashSet<String> result = new LinkedHashSet<>(left);
        result.retainAll(right);
        return result;
    }

    private LinkedHashSet<String> difference(Set<String> left, Set<String> right) {
        LinkedHashSet<String> result = new LinkedHashSet<>(left);
        result.removeAll(right);
        return result;
    }

    private LinkedHashSet<String> symmetricDifference(Set<String> left, Set<String> right) {
        LinkedHashSet<String> result = new LinkedHashSet<>(left);
        LinkedHashSet<String> rightOnly = new LinkedHashSet<>(right);
        result.removeAll(right);
        rightOnly.removeAll(left);
        result.addAll(rightOnly);
        return result;
    }

    private LinkedHashSet<String> collectReferencedSetNames(ExpressionNode expression) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        collectReferencedSetNames(expression, names);
        return names;
    }

    private void collectReferencedSetNames(ExpressionNode expression, LinkedHashSet<String> names) {
        if (expression instanceof IdentifierExpression identifier) {
            Object value = resolveSymbol(identifier.name());
            if (value instanceof Set<?>) {
                names.add(identifier.name());
            }
            return;
        }

        if (expression instanceof BinaryExpression binary) {
            collectReferencedSetNames(binary.left(), names);
            collectReferencedSetNames(binary.right(), names);
        }
    }

    private String shortLabelForExpression(ExpressionNode expression, int fallbackIndex) {
        if (expression instanceof IdentifierExpression identifier) {
            return identifier.name();
        }
        return "E" + fallbackIndex;
    }

    private String expressionToText(ExpressionNode expression, List<ExpressionNode> arguments) {
        if (expression != null) {
            return expressionToText(expression);
        }
        return arguments.stream()
                .map(this::expressionToText)
                .collect(Collectors.joining(", "));
    }

    private String expressionToText(ExpressionNode expression) {
        if (expression instanceof IdentifierExpression identifier) {
            return identifier.name();
        }
        if (expression instanceof IntegerLiteralExpression integerLiteral) {
            return String.valueOf(integerLiteral.value());
        }
        if (expression instanceof CharacterLiteralExpression characterLiteral) {
            return "'" + characterLiteral.value() + "'";
        }
        if (expression instanceof SetLiteralExpression setLiteral) {
            return "{" + setLiteral.elements().stream().map(this::expressionToText).collect(Collectors.joining(", ")) + "}";
        }
        if (expression instanceof BinaryExpression binary) {
            return "(" + expressionToText(binary.left()) + " " + symbolFor(binary.operator()) + " " + expressionToText(binary.right()) + ")";
        }
        return expression == null ? "" : expression.getClass().getSimpleName();
    }

    private String symbolFor(BinaryOperator operator) {
        return switch (operator) {
            case UNION -> "U";
            case INTERSECCION -> "∩";
            case DIFERENCIA -> "-";
            case DIFERENCIA_SIMETRICA -> "∆";
        };
    }

    private void enterScope() {
        scopes.push(new LinkedHashMap<>());
    }

    private void exitScope() {
        if (!scopes.isEmpty()) {
            scopes.pop();
        }
    }

    private Map<String, Object> currentScope() {
        Map<String, Object> scope = scopes.peek();
        if (scope == null) {
            throw new IllegalStateException("No hay un ambito activo para almacenar variables.");
        }
        return scope;
    }

    private String sanitizeName(String name) {
        if (name == null || name.isBlank()) {
            return DEFAULT_PROGRAM_NAME;
        }
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFKC);
        String safe = normalized.replaceAll("[^A-Za-z0-9._-]+", "_");
        return safe.isBlank() ? DEFAULT_PROGRAM_NAME : safe;
    }

    private static final class VennHtmlWriter {
        private final String template;

        private VennHtmlWriter() {
            this.template = loadTemplate();
        }

        private URI writeDiagram(VennDiagramSpec spec, String programName, int sequence) {
            try {
                Path outputDir = Paths.get("target", "venn");
                Files.createDirectories(outputDir);

                String timestamp = LocalDateTime.now().format(FILE_TIMESTAMP);
                String fileName = sanitizeFileName(programName) + "-venn-" + timestamp + "-" + sequence + "-" + UUID.randomUUID().toString().substring(0, 8) + ".html";
                Path outputFile = outputDir.resolve(fileName);

                String html = template
                        .replace("__TITLE__", escapeHtml(spec.title()))
                        .replace("__CAPTION__", escapeHtml(spec.caption()))
                        .replace("__SVG__", buildSvg(spec))
                        .replace("__SUMMARY__", buildSummary(spec));

                Files.writeString(outputFile, html, StandardCharsets.UTF_8);
                return outputFile.toUri();
            } catch (IOException ex) {
                throw new IllegalStateException("No fue posible escribir el archivo HTML del diagrama Venn.", ex);
            }
        }

        private String loadTemplate() {
            try (InputStream input = VennProgramExecutor.class.getResourceAsStream(TEMPLATE_RESOURCE)) {
                if (input == null) {
                    return fallbackTemplate();
                }
                return new String(input.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                throw new IllegalStateException("No fue posible cargar la plantilla HTML del diagrama Venn.", ex);
            }
        }

        private String fallbackTemplate() {
            return "<!doctype html><html lang=\"es\"><head><meta charset=\"UTF-8\"><title>__TITLE__</title></head><body>__SVG____SUMMARY__</body></html>";
        }

        private String buildSvg(VennDiagramSpec spec) {
            List<String> labels = spec.labels();
            List<LinkedHashSet<String>> sets = spec.sets();
            return switch (labels.size()) {
                case 1 -> buildSingleSetSvg(labels.get(0), sets.get(0), spec.highlightedRegions());
                case 2 -> buildTwoSetSvg(labels, sets, spec.highlightedRegions());
                case 3 -> buildThreeSetSvg(labels, sets, spec.highlightedRegions());
                default -> buildNoVennSvg(labels, spec.caption());
            };
        }

        private String buildSingleSetSvg(String label, LinkedHashSet<String> set, Set<String> highlights) {
            String title = escapeHtml(label);
            String elements = escapeHtml(formatElements(set));
            return "<svg viewBox='0 0 900 420' role='img' aria-label='Diagrama de un conjunto'>"
                    + "<defs>"
                    + colorDefs()
                    + "</defs>"
                    + "<rect x='0' y='0' width='900' height='420' rx='18' fill='#fbfcff' stroke='#e5e7eb'/>"
                    + circle(450, 210, 130, "set-a")
                    + "<text x='450' y='76' text-anchor='middle' class='set-label'>" + title + "</text>"
                    + regionBox(450, 210, 160, 90, "Solo A", elements, highlights.contains("single"))
                    + "</svg>";
        }

        private String buildTwoSetSvg(List<String> labels, List<LinkedHashSet<String>> sets, Set<String> highlights) {
            LinkedHashSet<String> a = sets.get(0);
            LinkedHashSet<String> b = sets.get(1);
            String onlyA = escapeHtml(formatElements(difference(a, b)));
            String onlyB = escapeHtml(formatElements(difference(b, a)));
            String both = escapeHtml(formatElements(intersection(a, b)));

            return "<svg viewBox='0 0 900 470' role='img' aria-label='Diagrama de dos conjuntos'>"
                    + "<defs>" + colorDefs() + "</defs>"
                    + "<rect x='0' y='0' width='900' height='470' rx='18' fill='#fbfcff' stroke='#e5e7eb'/>"
                    + circle(360, 240, 150, "set-a")
                    + circle(540, 240, 150, "set-b")
                    + "<text x='360' y='72' text-anchor='middle' class='set-label'>" + escapeHtml(labels.get(0)) + " (" + a.size() + ")</text>"
                    + "<text x='540' y='72' text-anchor='middle' class='set-label'>" + escapeHtml(labels.get(1)) + " (" + b.size() + ")</text>"
                    + regionBox(285, 245, 150, 95, escapeHtml(labels.get(0) + " solo"), onlyA, highlights.contains("aOnly"))
                    + regionBox(450, 245, 160, 100, escapeHtml(labels.get(0) + " ∩ " + labels.get(1)), both, highlights.contains("both"))
                    + regionBox(615, 245, 150, 95, escapeHtml(labels.get(1) + " solo"), onlyB, highlights.contains("bOnly"))
                    + "</svg>";
        }

        private String buildThreeSetSvg(List<String> labels, List<LinkedHashSet<String>> sets, Set<String> highlights) {
            LinkedHashSet<String> a = sets.get(0);
            LinkedHashSet<String> b = sets.get(1);
            LinkedHashSet<String> c = sets.get(2);

            LinkedHashSet<String> ab = intersection(a, b);
            LinkedHashSet<String> ac = intersection(a, c);
            LinkedHashSet<String> bc = intersection(b, c);
            LinkedHashSet<String> abc = intersection(ab, c);

            String onlyAElements = escapeHtml(formatElements(singletonsFrom(a, ab, ac, abc)));
            String onlyBElements = escapeHtml(formatElements(singletonsFrom(b, ab, bc, abc)));
            String onlyCElements = escapeHtml(formatElements(singletonsFrom(c, ac, bc, abc)));
            String onlyABElements = escapeHtml(formatElements(pairRegion(ab, abc)));
            String onlyACElements = escapeHtml(formatElements(pairRegion(ac, abc)));
            String onlyBCElements = escapeHtml(formatElements(pairRegion(bc, abc)));
            String abcElements = escapeHtml(formatElements(abc));

            return "<svg viewBox='0 0 900 560' role='img' aria-label='Diagrama de tres conjuntos'>"
                    + "<defs>" + colorDefs() + "</defs>"
                    + "<rect x='0' y='0' width='900' height='560' rx='18' fill='#fbfcff' stroke='#e5e7eb'/>"
                    + circle(360, 230, 150, "set-a")
                    + circle(540, 230, 150, "set-b")
                    + circle(450, 360, 150, "set-c")
                    + "<text x='360' y='72' text-anchor='middle' class='set-label'>" + escapeHtml(labels.get(0)) + " (" + a.size() + ")</text>"
                    + "<text x='540' y='72' text-anchor='middle' class='set-label'>" + escapeHtml(labels.get(1)) + " (" + b.size() + ")</text>"
                    + "<text x='450' y='520' text-anchor='middle' class='set-label'>" + escapeHtml(labels.get(2)) + " (" + c.size() + ")</text>"
                    + regionBox(300, 190, 145, 95, escapeHtml(labels.get(0) + " solo"), onlyAElements, highlights.contains("aOnly"))
                    + regionBox(600, 190, 145, 95, escapeHtml(labels.get(1) + " solo"), onlyBElements, highlights.contains("bOnly"))
                    + regionBox(450, 450, 155, 95, escapeHtml(labels.get(2) + " solo"), onlyCElements, highlights.contains("cOnly"))
                    + regionBox(450, 185, 160, 85, escapeHtml(labels.get(0) + " ∩ " + labels.get(1)), onlyABElements, highlights.contains("ab"))
                    + regionBox(375, 320, 150, 95, escapeHtml(labels.get(0) + " ∩ " + labels.get(2)), onlyACElements, highlights.contains("ac"))
                    + regionBox(525, 320, 150, 95, escapeHtml(labels.get(1) + " ∩ " + labels.get(2)), onlyBCElements, highlights.contains("bc"))
                    + regionBox(450, 255, 150, 85, escapeHtml(labels.get(0) + " ∩ " + labels.get(1) + " ∩ " + labels.get(2)), abcElements, highlights.contains("abc"))
                    + "</svg>";
        }

        private String buildNoVennSvg(List<String> labels, String caption) {
            return "<svg viewBox='0 0 900 320' role='img' aria-label='Diagrama no soportado'>"
                    + "<defs>" + colorDefs() + "</defs>"
                    + "<rect x='0' y='0' width='900' height='320' rx='18' fill='#fbfcff' stroke='#e5e7eb'/>"
                    + "<text x='450' y='120' text-anchor='middle' class='set-label'>Vista local generada</text>"
                    + "<text x='450' y='160' text-anchor='middle' class='elements'>"
                    + escapeHtml(caption)
                    + "</text>"
                    + "<text x='450' y='215' text-anchor='middle' class='elements'>Conjuntos: "
                    + escapeHtml(String.join(", ", labels))
                    + "</text>"
                    + "</svg>";
        }

        private String buildSummary(VennDiagramSpec spec) {
            StringBuilder builder = new StringBuilder();
            builder.append("<table><thead><tr><th>Conjunto</th><th>Elementos</th></tr></thead><tbody>");
            for (int i = 0; i < spec.labels().size(); i++) {
                String label = escapeHtml(spec.labels().get(i));
                LinkedHashSet<String> set = spec.sets().get(i);
                builder.append("<tr><th>").append(label).append("</th><td>");
                builder.append("<span class='pill'>").append(set.size()).append(" elementos</span>");
                builder.append("<code>").append(escapeHtml(formatElements(set))).append("</code>");
                builder.append("</td></tr>");
            }
            builder.append("</tbody></table>");
            return builder.toString();
        }

        private String regionBox(int x, int y, int width, int height, String title, String elements, boolean highlight) {
            int left = x - (width / 2);
            int top = y - (height / 2);
            return "<foreignObject x='" + left + "' y='" + top + "' width='" + width + "' height='" + height + "'>"
                    + "<div xmlns='http://www.w3.org/1999/xhtml' class='region-box" + (highlight ? " highlight" : "") + "'>"
                    + "<div class='region-title'>" + title + "</div>"
                    + "<div class='region-elements'>" + elements + "</div>"
                    + "</div></foreignObject>";
        }

        private LinkedHashSet<String> singletonsFrom(LinkedHashSet<String> base, LinkedHashSet<String> ab, LinkedHashSet<String> ac, LinkedHashSet<String> abc) {
            LinkedHashSet<String> result = new LinkedHashSet<>(base);
            result.removeAll(ab);
            result.removeAll(ac);
            result.removeAll(abc);
            return result;
        }

        private LinkedHashSet<String> pairRegion(LinkedHashSet<String> pair, LinkedHashSet<String> abc) {
            LinkedHashSet<String> result = new LinkedHashSet<>(pair);
            result.removeAll(abc);
            return result;
        }

        private String formatElements(LinkedHashSet<String> set) {
            return "{" + String.join(", ", set) + "}";
        }

        private String colorDefs() {
            return "<style>"
                    + ".set-a{fill:#2563eb;fill-opacity:.05;stroke:#1d4ed8;stroke-width:3}"
                    + ".set-b{fill:#f59e0b;fill-opacity:.05;stroke:#d97706;stroke-width:3}"
                    + ".set-c{fill:#10b981;fill-opacity:.05;stroke:#059669;stroke-width:3}"
                    + ".set-label{font-family:Arial,Helvetica,sans-serif;font-size:18px;font-weight:700;fill:#111827}"
                    + ".region-box{width:100%;height:100%;display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center;gap:4px;overflow:hidden;padding:2px 4px;box-sizing:border-box;font-family:Arial,Helvetica,sans-serif;color:#111827;border-radius:14px;background:transparent;transition:all .15s ease-in-out}"
                    + ".region-box.highlight{background:rgba(250,204,21,0.38);box-shadow:0 0 0 2px rgba(180,83,9,0.65) inset;transform:scale(1.01)}"
                    + ".region-title{font-size:11px;font-weight:700;color:#374151;line-height:1.1}"
                    + ".region-elements{font-size:12px;font-weight:700;line-height:1.2;white-space:normal;word-break:break-word;color:#111827}"
                    + ".elements{font-family:Arial,Helvetica,sans-serif;font-size:15px;fill:#374151}"
                    + "</style>";
        }

        private String circle(int cx, int cy, int r, String cssClass) {
            return "<circle cx='" + cx + "' cy='" + cy + "' r='" + r + "' class='" + cssClass + "'/>";
        }

        private LinkedHashSet<String> difference(Set<String> left, Set<String> right) {
            LinkedHashSet<String> result = new LinkedHashSet<>(left);
            result.removeAll(right);
            return result;
        }

        private LinkedHashSet<String> intersection(Set<String> left, Set<String> right) {
            LinkedHashSet<String> result = new LinkedHashSet<>(left);
            result.retainAll(right);
            return result;
        }

        private String sanitizeFileName(String name) {
            String normalized = Normalizer.normalize(name == null ? DEFAULT_PROGRAM_NAME : name, Normalizer.Form.NFKC);
            String safe = normalized.replaceAll("[^A-Za-z0-9._-]+", "_");
            return safe.isBlank() ? DEFAULT_PROGRAM_NAME : safe;
        }

        private String escapeHtml(String value) {
            if (value == null || value.isEmpty()) {
                return "";
            }
            StringBuilder builder = new StringBuilder(value.length() + 16);
            for (char ch : value.toCharArray()) {
                switch (ch) {
                    case '&' -> builder.append("&amp;");
                    case '<' -> builder.append("&lt;");
                    case '>' -> builder.append("&gt;");
                    case '"' -> builder.append("&quot;");
                    case '\'' -> builder.append("&#39;");
                    default -> builder.append(ch);
                }
            }
            return builder.toString();
        }
    }

    private record VennDiagramSpec(String title, String caption, List<String> labels, List<LinkedHashSet<String>> sets, String note, Set<String> highlightedRegions) {
    }
}



