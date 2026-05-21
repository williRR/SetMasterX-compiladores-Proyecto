package com.setmasterx;

import javax.swing.JFileChooser;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

public class Main {

    public static void main(String[] args) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Selecciona archivo fuente de SetMaster X");
        chooser.setFileFilter(new FileNameExtensionFilter("SetMaster X (*.cs, *.txt)", "cs", "txt"));

        int result = chooser.showOpenDialog(null);
        if (result != JFileChooser.APPROVE_OPTION) {
            System.out.println("No se selecciono archivo.");
            return;
        }

        try (Reader reader = new InputStreamReader(
                new FileInputStream(chooser.getSelectedFile()), StandardCharsets.UTF_8)) {

            Lexer lexer = new Lexer(reader);
            Parser parser = new Parser(lexer);

            // Ejecucion normal del parser
            parser.parse();

            // Si quieres ver trazas detalladas del parser, usa:
            // parser.debug_parse();

            System.out.println("Analisis sintactico completado sin errores.");

        } catch (RuntimeException e) {
            // Aqui suelen caer errores lexicos lanzados desde Lexer.flex
            System.err.println("Error lexico: " + e.getMessage());
        } catch (Exception e) {
            // Aqui suelen caer errores del parser u otros errores de ejecucion
            System.err.println("Error al procesar archivo: " + e.getMessage());
        }
    }
}
