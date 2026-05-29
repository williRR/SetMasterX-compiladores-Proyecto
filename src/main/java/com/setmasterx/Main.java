package com.setmasterx;

import com.setmasterx.ast.ProgramNode;
import com.setmasterx.semantic.SemanticAnalyzer;
import com.setmasterx.semantic.SemanticError;
import com.setmasterx.venn.VennProgramExecutor;
import java_cup.runtime.Symbol;

import javax.swing.JFileChooser;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.io.File;
import java.net.URI;
import java.awt.Desktop;
import java.util.prefs.Preferences;
import java.util.List;

public class Main {

    public static void main(String[] args) {
        // Preferences para recordar la ultima ruta
        Preferences prefs = Preferences.userNodeForPackage(Main.class);
        String lastDir = prefs.get("lastDir", null);

        JFileChooser chooser = new JFileChooser();

        // Si hay una ruta guardada y existe, usarla como directorio inicial
        if (lastDir != null) {
            File dir = new File(lastDir);
            if (dir.exists() && dir.isDirectory()) {
                chooser.setCurrentDirectory(dir);
            }
        }

        chooser.setDialogTitle("Selecciona archivo fuente de SetMaster X");
        chooser.setFileFilter(new FileNameExtensionFilter("SetMaster X (*.cs, *.txt)", "cs", "txt"));

        int result = chooser.showOpenDialog(null);
        if (result != JFileChooser.APPROVE_OPTION) {
            System.out.println("No se selecciono archivo.");
            return;
        }

        // Guardar la carpeta padre seleccionada en Preferences para la proxima ejecución
        File selected = chooser.getSelectedFile();
        if (selected == null) {
            System.out.println("No se selecciono archivo.");
            return;
        }
        String parent = selected.getParent();
        if (parent != null) {
            try {
                prefs.put("lastDir", parent);
                prefs.flush(); //fuerza persistencia inmediata
            } catch (Exception e) {
                // No fatal: seguimos sin interrumpir la ejecucion si falla el guardado
                System.err.println("No se pudo guardar la ruta: " + e.getMessage());
            }
        }
        try (Reader reader = new InputStreamReader(
                new FileInputStream(selected), StandardCharsets.UTF_8)) {

            Lexer lexer = new Lexer(reader);
            Parser parser = new Parser(lexer);

            // El parser devuelve el AST del programa para ejecutar analisis semantico.
            Symbol parseResult = parser.parse();
            ProgramNode program = (ProgramNode) parseResult.value;

            System.out.println("Analisis sintactico completado sin errores.");

            SemanticAnalyzer semanticAnalyzer = new SemanticAnalyzer();
            List<SemanticError> semanticErrors = semanticAnalyzer.analyze(program);
            if (semanticErrors.isEmpty()) {
                System.out.println("Analisis semantico completado sin errores.");
                VennProgramExecutor vennProgramExecutor = new VennProgramExecutor();
                List<URI> vennUrls = vennProgramExecutor.execute(program);
                if (vennUrls.isEmpty()) {
                    System.out.println("No se encontro ninguna instruccion VENN para generar.");
                } else {
                    System.out.println("Se generaron " + vennUrls.size() + " diagrama(s) Venn.");
                    if (Desktop.isDesktopSupported()) {
                        try {
                            Desktop.getDesktop().browse(vennUrls.get(0));
                        } catch (Exception browserError) {
                            System.err.println("No se pudo abrir el navegador automaticamente: " + browserError.getMessage());
                        }
                    }
                }
            } else {
                for (SemanticError semanticError : semanticErrors) {
                    System.err.println(semanticError);
                }
                System.err.println("Se detectaron " + semanticErrors.size() + " error(es) semantico(s).");
            }

        } catch (RuntimeException e) {
            // Aqui suelen caer errores lexicos lanzados desde Lexer.flex
            System.err.println("Error lexico: " + e.getMessage());
        } catch (Exception e) {
            // Aqui suelen caer errores del parser u otros errores de ejecucion
            System.err.println("Error al procesar archivo: " + e.getMessage());
        }
    }
}
