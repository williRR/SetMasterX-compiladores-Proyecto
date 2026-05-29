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
            executeStatement(ifStatement.body(), generated);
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
            ExpressionNode expression = args.get(0);
            LinkedHashSet<String> referencedSets = collectReferencedSetNames(expression);
            if (!referencedSets.isEmpty() && referencedSets.size() <= 3) {
                List<String> labels = new ArrayList<>();
                List<LinkedHashSet<String>> values = new ArrayList<>();
                boolean allValid = true;
                for (String setName : referencedSets) {
                    Object value = resolveSymbol(setName);
                    if (!(value instanceof Set<?> rawSet)) {
                        allValid = false;
                        break;
                    }
                    labels.add(setName);
                    values.add(normalizeSet(rawSet));
                }
                if (allValid) {
                    return new VennDiagramSpec(
                            buildTitle(),
                            captionBase,
                            labels,
                            values,
                            ""
                    );
                }
            }

            LinkedHashSet<String> evaluated = renderableSet(evaluateExpression(expression));
            return new VennDiagramSpec(
                    buildTitle(),
                    captionBase + " " + LIMITED_NOTE,
                    List.of(shortLabelForExpression(expression, 1)),
                    List.of(evaluated),
                    LIMITED_NOTE
            );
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
        return new VennDiagramSpec(buildTitle(), caption, labels, values, note);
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
                case 1 -> buildSingleSetSvg(labels.get(0), sets.get(0));
                case 2 -> buildTwoSetSvg(labels, sets);
                case 3 -> buildThreeSetSvg(labels, sets);
                default -> buildNoVennSvg(labels, spec.caption());
            };
        }

        private String buildSingleSetSvg(String label, LinkedHashSet<String> set) {
            String title = escapeHtml(label) + " (" + set.size() + ")";
            String elements = escapeHtml("{" + String.join(", ", set) + "}");
            return "<svg viewBox='0 0 900 420' role='img' aria-label='Diagrama de un conjunto'>"
                    + "<defs>"
                    + colorDefs()
                    + "</defs>"
                    + "<rect x='0' y='0' width='900' height='420' rx='18' fill='#fbfcff' stroke='#e5e7eb'/>"
                    + circle(450, 210, 130, "set-a")
                    + "<text x='450' y='76' text-anchor='middle' class='set-label'>" + title + "</text>"
                    + "<text x='450' y='215' text-anchor='middle' class='count'>" + set.size() + "</text>"
                    + "<text x='450' y='372' text-anchor='middle' class='elements'>" + elements + "</text>"
                    + "</svg>";
        }

        private String buildTwoSetSvg(List<String> labels, List<LinkedHashSet<String>> sets) {
            LinkedHashSet<String> a = sets.get(0);
            LinkedHashSet<String> b = sets.get(1);
            int onlyA = difference(a, b).size();
            int onlyB = difference(b, a).size();
            int both = intersection(a, b).size();

            return "<svg viewBox='0 0 900 470' role='img' aria-label='Diagrama de dos conjuntos'>"
                    + "<defs>" + colorDefs() + "</defs>"
                    + "<rect x='0' y='0' width='900' height='470' rx='18' fill='#fbfcff' stroke='#e5e7eb'/>"
                    + circle(360, 240, 150, "set-a")
                    + circle(540, 240, 150, "set-b")
                    + "<text x='360' y='72' text-anchor='middle' class='set-label'>" + escapeHtml(labels.get(0)) + " (" + a.size() + ")</text>"
                    + "<text x='540' y='72' text-anchor='middle' class='set-label'>" + escapeHtml(labels.get(1)) + " (" + b.size() + ")</text>"
                    + "<text x='295' y='255' text-anchor='middle' class='count'>" + onlyA + "</text>"
                    + "<text x='450' y='255' text-anchor='middle' class='count'>" + both + "</text>"
                    + "<text x='605' y='255' text-anchor='middle' class='count'>" + onlyB + "</text>"
                    + "<text x='450' y='430' text-anchor='middle' class='elements'>A: " + escapeHtml(formatElements(a)) + " • B: " + escapeHtml(formatElements(b)) + "</text>"
                    + "</svg>";
        }

        private String buildThreeSetSvg(List<String> labels, List<LinkedHashSet<String>> sets) {
            LinkedHashSet<String> a = sets.get(0);
            LinkedHashSet<String> b = sets.get(1);
            LinkedHashSet<String> c = sets.get(2);

            LinkedHashSet<String> ab = intersection(a, b);
            LinkedHashSet<String> ac = intersection(a, c);
            LinkedHashSet<String> bc = intersection(b, c);
            LinkedHashSet<String> abc = intersection(ab, c);

            int onlyA = a.size() - ab.size() - ac.size() + abc.size();
            int onlyB = b.size() - ab.size() - bc.size() + abc.size();
            int onlyC = c.size() - ac.size() - bc.size() + abc.size();
            int onlyAB = ab.size() - abc.size();
            int onlyAC = ac.size() - abc.size();
            int onlyBC = bc.size() - abc.size();

            return "<svg viewBox='0 0 900 560' role='img' aria-label='Diagrama de tres conjuntos'>"
                    + "<defs>" + colorDefs() + "</defs>"
                    + "<rect x='0' y='0' width='900' height='560' rx='18' fill='#fbfcff' stroke='#e5e7eb'/>"
                    + circle(360, 230, 150, "set-a")
                    + circle(540, 230, 150, "set-b")
                    + circle(450, 360, 150, "set-c")
                    + "<text x='360' y='72' text-anchor='middle' class='set-label'>" + escapeHtml(labels.get(0)) + " (" + a.size() + ")</text>"
                    + "<text x='540' y='72' text-anchor='middle' class='set-label'>" + escapeHtml(labels.get(1)) + " (" + b.size() + ")</text>"
                    + "<text x='450' y='520' text-anchor='middle' class='set-label'>" + escapeHtml(labels.get(2)) + " (" + c.size() + ")</text>"
                    + "<text x='320' y='180' text-anchor='middle' class='count'>" + onlyA + "</text>"
                    + "<text x='580' y='180' text-anchor='middle' class='count'>" + onlyB + "</text>"
                    + "<text x='450' y='435' text-anchor='middle' class='count'>" + onlyC + "</text>"
                    + "<text x='450' y='185' text-anchor='middle' class='count'>" + onlyAB + "</text>"
                    + "<text x='390' y='305' text-anchor='middle' class='count'>" + onlyAC + "</text>"
                    + "<text x='510' y='305' text-anchor='middle' class='count'>" + onlyBC + "</text>"
                    + "<text x='450' y='255' text-anchor='middle' class='count'>" + abc.size() + "</text>"
                    + "<text x='450' y='545' text-anchor='middle' class='elements'>"
                    + "A: " + escapeHtml(formatElements(a))
                    + " • B: " + escapeHtml(formatElements(b))
                    + " • C: " + escapeHtml(formatElements(c))
                    + "</text>"
                    + "</svg>";
        }

        private String buildNoVennSvg(List<String> labels, String caption) {
            StringBuilder builder = new StringBuilder();
            builder.append("<svg viewBox='0 0 900 320' role='img' aria-label='Diagrama no soportado'>");
            builder.append("<defs>").append(colorDefs()).append("</defs>");
            builder.append("<rect x='0' y='0' width='900' height='320' rx='18' fill='#fbfcff' stroke='#e5e7eb'/>");
            builder.append("<text x='450' y='120' text-anchor='middle' class='set-label'>Vista local generada</text>");
            builder.append("<text x='450' y='160' text-anchor='middle' class='elements'>");
            builder.append(escapeHtml(caption));
            builder.append("</text>");
            builder.append("<text x='450' y='215' text-anchor='middle' class='elements'>Conjuntos: ");
            builder.append(escapeHtml(String.join(", ", labels)));
            builder.append("</text>");
            builder.append("</svg>");
            return builder.toString();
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

        private String formatElements(LinkedHashSet<String> set) {
            return "{" + String.join(", ", set) + "}";
        }

        private String colorDefs() {
            return "<style>"
                    + ".set-a{fill:#2563eb;fill-opacity:.28;stroke:#1d4ed8;stroke-width:3}"
                    + ".set-b{fill:#f59e0b;fill-opacity:.28;stroke:#d97706;stroke-width:3}"
                    + ".set-c{fill:#10b981;fill-opacity:.28;stroke:#059669;stroke-width:3}"
                    + ".set-label{font-family:Arial,Helvetica,sans-serif;font-size:18px;font-weight:700;fill:#111827}"
                    + ".count{font-family:Arial,Helvetica,sans-serif;font-size:22px;font-weight:700;fill:#111827}"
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

    private record VennDiagramSpec(String title, String caption, List<String> labels, List<LinkedHashSet<String>> sets, String note) {
    }
}



