/*
 * (c) 2026 Glowing Cat Software
 */

/**
 * ExportCli.java
 *
 * Command-line exporter: converts a Markdown document to HTML, PDF, Word, RTF,
 * plain text, TextBundle, or TextPack without opening the editor.
 */
package com.glowingcat;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Entry point for {@code purpleplatypus-export}. The output format is chosen from the
 * output file's extension. Uses the same conversions as File &gt; Export, and the fonts
 * and light/dark theme from the app's settings.
 */
public final class ExportCli {

    /** Exit status for success. */
    static final int OK = 0;
    /** Exit status when the export itself failed. */
    static final int FAILED = 1;
    /** Exit status for a bad command line. */
    static final int USAGE = 2;

    private ExportCli() {}

    static final String USAGE_TEXT = """
            Usage: purpleplatypus-export -i INPUT -o OUTPUT [options]

            Converts a Markdown document. The format is chosen from OUTPUT's extension:
              .html .htm    HTML
              .pdf          PDF (printed through the system's print service; needs a printer installed)
              .docx         Word document
              .rtf          Rich Text Format
              .txt .text    plain text
              .textbundle   TextBundle folder
              .textpack     TextPack file

            INPUT is a Markdown or text file, or a .textbundle folder.

            HTML options:
              --self-contained    all five options below, so the file needs nothing from the web
              --embed-images      embed local PNG, JPEG, GIF, WebP and BMP images
              --embed-svg         embed SVG images, local or on the web, as inline <svg>
              --embed-styles      embed local stylesheets loaded with @import
              --mathml            convert math to MathML (also --embed-math)
              --mermaid-svg       convert Mermaid diagrams to SVG
              --convert-links     change links to .md files into links to .html files

            HTML and PDF options:
              --css FILE          use your own stylesheet instead of the one set in Settings
                                  (--css= with no file uses only the built-in style)
              --no-builtin-css    leave out all PurplePlatypus styles (your --css or Settings
                                  stylesheet is still used)
              --light, --dark     theme (default: the app's setting)

            Other options:
              -h, --help          show this help
              --version           show the version

            Options may start with one dash or two (-self-contained or --self-contained).
            Converting math or Mermaid, and PDF export, need a graphical session.
            """;

    /** Parsed command line. */
    record Args(File input, File output, HtmlExportProcessor.Options options,
                Boolean dark, boolean help, boolean version, List<String> htmlOptionsUsed, String css,
                boolean noBuiltinCss) {}

    /** Thrown for a bad command line; the message is shown with a pointer to --help. */
    static final class UsageException extends Exception {
        UsageException(String message) {
            super(message);
        }
    }

    /** Parses the arguments. */
    static Args parse(String[] argv) throws UsageException {
        File input = null;
        File output = null;
        boolean embedImages = false, embedSvg = false, embedStyles = false, mathMl = false,
                mermaidSvg = false, convertLinks = false, help = false, version = false;
        Boolean dark = null;
        String css = null;
        boolean noBuiltinCss = false;
        List<String> htmlOptions = new ArrayList<>();

        for (int i = 0; i < argv.length; i++) {
            String arg = argv[i];
            String value = null;
            String name = arg;
            if (arg.startsWith("--")) {
                name = arg.substring(2);
            } else if (arg.startsWith("-") && arg.length() > 1) {
                name = arg.substring(1);
            } else {
                throw new UsageException("unexpected argument: " + arg);
            }
            int eq = name.indexOf('=');
            if (eq >= 0) {
                value = name.substring(eq + 1);
                name = name.substring(0, eq);
            }
            switch (name) {
                case "i", "input", "o", "output" -> {
                    if (value == null) {
                        if (i + 1 >= argv.length) throw new UsageException(arg + " needs a file name");
                        value = argv[++i];
                    }
                    if (name.startsWith("i")) {
                        if (input != null) throw new UsageException("only one input file is allowed");
                        input = new File(value);
                    } else {
                        if (output != null) throw new UsageException("only one output file is allowed");
                        output = new File(value);
                    }
                }
                case "self-contained" -> {
                    embedImages = embedSvg = embedStyles = mathMl = mermaidSvg = true;
                    htmlOptions.add(arg);
                }
                case "embed-images" -> { embedImages = true; htmlOptions.add(arg); }
                case "embed-svg" -> { embedSvg = true; htmlOptions.add(arg); }
                case "embed-styles" -> { embedStyles = true; htmlOptions.add(arg); }
                case "mathml", "embed-math" -> { mathMl = true; htmlOptions.add(arg); }
                case "mermaid-svg" -> { mermaidSvg = true; htmlOptions.add(arg); }
                case "convert-links" -> { convertLinks = true; htmlOptions.add(arg); }
                case "css" -> {
                    if (value == null) {
                        if (i + 1 >= argv.length) throw new UsageException(arg + " needs a file name");
                        value = argv[++i];
                    }
                    css = value;
                }
                case "no-builtin-css" -> noBuiltinCss = true;
                case "dark" -> dark = Boolean.TRUE;
                case "light" -> dark = Boolean.FALSE;
                case "h", "help" -> help = true;
                case "version" -> version = true;
                default -> throw new UsageException("unknown option: " + arg);
            }
            if (value != null && !List.of("i", "input", "o", "output", "css").contains(name)) {
                throw new UsageException(arg + " does not take a value");
            }
        }
        if (!help && !version) {
            if (input == null) throw new UsageException("no input file (use -i INPUT)");
            if (output == null) throw new UsageException("no output file (use -o OUTPUT)");
            if (DocumentExporter.Format.forFileName(output.getName()) == null) {
                throw new UsageException("can't tell the format from the output file name: " + output.getName()
                        + " (use .html, .pdf, .docx, .rtf, .txt, .textbundle, or .textpack)");
            }
        }
        return new Args(input, output,
                new HtmlExportProcessor.Options(embedImages, embedSvg, embedStyles, mathMl, mermaidSvg, convertLinks),
                dark, help, version, htmlOptions, css, noBuiltinCss);
    }

    /** Held so the logger (and its level) isn't garbage collected. */
    private static final java.util.logging.Logger JAVAFX_LOG =
            java.util.logging.Logger.getLogger("javafx");

    public static void main(String[] argv) {
        // JavaFX logs a warning when loaded from the class path, and Apache POI's Log4j API
        // reports that it has no logging backend. Neither means anything to a CLI user.
        JAVAFX_LOG.setLevel(java.util.logging.Level.OFF);
        System.setProperty("log4j2.statusLoggerLevel", "OFF");
        System.setProperty("log4j2.loggerContextFactory", "org.apache.logging.log4j.simple.SimpleLoggerContextFactory");
        int status = run(argv, System.out, System.err);
        // JavaFX, if it was started, keeps the process alive
        System.exit(status);
    }

    /** Runs the exporter and returns the exit status. */
    static int run(String[] argv, PrintStream out, PrintStream err) {
        Args args;
        try {
            args = parse(argv);
        } catch (UsageException e) {
            err.println("purpleplatypus-export: " + e.getMessage());
            err.println("Try 'purpleplatypus-export --help' for more information.");
            return USAGE;
        }
        if (args.help()) {
            out.print(USAGE_TEXT);
            return OK;
        }
        if (args.version()) {
            out.println("purpleplatypus-export " + AppVersion.get());
            return OK;
        }

        File source = args.input().getAbsoluteFile();
        if (source.isDirectory() && source.getName().toLowerCase().endsWith(".textbundle")) {
            File text = new File(source, "text.md");
            if (!text.isFile()) text = new File(source, "text.markdown");
            source = text;
        }
        if (!source.isFile()) {
            err.println("purpleplatypus-export: input file not found: " + args.input());
            return FAILED;
        }
        File output = args.output().getAbsoluteFile();
        if (output.equals(source)) {
            err.println("purpleplatypus-export: the output file is the input file");
            return FAILED;
        }
        DocumentExporter.Format format = DocumentExporter.Format.forFileName(output.getName());
        if (format != DocumentExporter.Format.HTML && !args.htmlOptionsUsed().isEmpty()) {
            err.println("purpleplatypus-export: warning: ignoring HTML-only options for "
                    + format.name().toLowerCase() + " output: " + String.join(" ", args.htmlOptionsUsed()));
        }

        if ((args.css() != null || args.noBuiltinCss())
                && format != DocumentExporter.Format.HTML && format != DocumentExporter.Format.PDF) {
            err.println("purpleplatypus-export: warning: ignoring --css and --no-builtin-css for "
                    + format.name().toLowerCase() + " output");
        }

        try {
            String markdown = Files.readString(source.toPath(), StandardCharsets.UTF_8);
            Preferences prefs = Preferences.load();
            if (args.dark() != null) prefs.setDarkMode(args.dark());
            prefs.setBuiltinStyleOmitted(args.noBuiltinCss());
            if (args.css() != null) {
                if (!args.css().isEmpty() && !UserStylesheet.isUsable(args.css())) {
                    err.println("purpleplatypus-export: stylesheet not found: " + args.css());
                    return FAILED;
                }
                prefs.setPreviewStylesheet(args.css());
            }
            File parent = output.getParentFile();
            if (parent != null) Files.createDirectories(parent.toPath());

            switch (format) {
                case HTML -> {
                    DocumentExporter.HtmlResult r = DocumentExporter.exportHtml(markdown, source, args.options(),
                            prefs, DocumentExporter.defaultFetcher());
                    Files.writeString(output.toPath(), r.html(), StandardCharsets.UTF_8);
                    if (!r.converted()) {
                        err.println("purpleplatypus-export: warning: math or Mermaid diagrams could not be "
                                + "converted (JavaFX needs a graphical session); the file loads MathJax and "
                                + "Mermaid from the internet instead");
                    }
                }
                case PDF -> DocumentExporter.exportPdf(markdown, source, prefs, output);
                case DOCX -> DocumentExporter.exportDocx(markdown, source, output);
                case RTF -> Files.writeString(output.toPath(), DocumentExporter.toRtf(markdown), StandardCharsets.UTF_8);
                case TEXT -> Files.writeString(output.toPath(), DocumentExporter.toPlainText(markdown),
                        StandardCharsets.UTF_8);
                case TEXTBUNDLE -> DocumentExporter.exportTextBundle(markdown, source, output.toPath());
                case TEXTPACK -> DocumentExporter.exportTextPack(markdown, source, output.toPath());
            }
            return OK;
        } catch (IOException e) {
            err.println("purpleplatypus-export: " + e.getMessage());
            return FAILED;
        } catch (Exception e) {
            err.println("purpleplatypus-export: export failed: " + e);
            return FAILED;
        }
    }
}
