package com.glowingcat;

import org.apache.poi.xwpf.usermodel.*;
import org.apache.xmlbeans.XmlCursor;
import org.apache.xmlbeans.XmlObject;
import org.commonmark.ext.gfm.strikethrough.Strikethrough;
import org.commonmark.ext.gfm.tables.*;
import org.commonmark.ext.ins.Ins;
import org.commonmark.ext.task.list.items.TaskListItemMarker;
import org.commonmark.node.*;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.*;
import org.w3c.dom.Document;
import uk.ac.ed.ph.snuggletex.SnuggleEngine;
import uk.ac.ed.ph.snuggletex.SnuggleInput;
import uk.ac.ed.ph.snuggletex.SnuggleSession;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMResult;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamSource;
import java.io.*;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/**
 * Exports markdown content to DOCX format using Apache POI.
 * Walks the commonmark AST to create properly styled Word documents.
 * Supports headings, bold, italic, strikethrough, underline, code,
 * block quotes, lists (ordered, unordered, task), tables, links,
 * images, horizontal rules, and LaTeX math (converted via SnuggleTeX + OMML).
 */
public class DocxExporter {

    private final XWPFDocument document;
    private final File sourceFile;
    private Transformer mml2ommlTransformer;
    private final SnuggleEngine snuggleEngine;
    private int listLevel = 0;
    private boolean inOrderedList = false;
    private int orderedItemNumber = 0;

    // Inline formatting state
    private boolean bold = false;
    private boolean italic = false;
    private boolean strikethrough = false;
    private boolean underline = false;
    private boolean subscript = false;
    private boolean superscript = false;
    private String linkUrl = null;

    public DocxExporter(File sourceFile) {
        this.sourceFile = sourceFile;
        this.document = new XWPFDocument();
        addHeadingStyles();
        this.snuggleEngine = new SnuggleEngine();
        initMathTransformer();
    }

    /**
     * A new XWPFDocument has no style definitions, so paragraphs tagged "Heading1".."Heading6"
     * would render as ordinary text. Define the six heading styles (bold, graduated sizes,
     * outline levels so Word's navigation pane and TOC recognise them).
     */
    private void addHeadingStyles() {
        XWPFStyles styles = document.createStyles();
        // Font sizes in half-points: 24pt, 20pt, 16pt, 14pt, 12pt, 11pt.
        int[] halfPoints = {48, 40, 32, 28, 24, 22};
        for (int level = 1; level <= 6; level++) {
            String id = "Heading" + level;
            CTStyle ct = CTStyle.Factory.newInstance();
            ct.setType(STStyleType.PARAGRAPH);
            ct.setStyleId(id);
            ct.addNewName().setVal("heading " + level);
            ct.addNewNext().setVal("Normal");
            ct.addNewUiPriority().setVal(java.math.BigInteger.valueOf(9));
            ct.addNewQFormat();

            CTPPrGeneral ppr = ct.addNewPPr();
            ppr.addNewKeepNext();
            ppr.addNewKeepLines();
            CTSpacing spacing = ppr.addNewSpacing();
            spacing.setBefore(java.math.BigInteger.valueOf(level == 1 ? 360 : 240));
            spacing.setAfter(java.math.BigInteger.valueOf(120));
            ppr.addNewOutlineLvl().setVal(java.math.BigInteger.valueOf(level - 1));

            CTRPr rpr = ct.addNewRPr();
            rpr.addNewB();
            rpr.addNewSz().setVal(java.math.BigInteger.valueOf(halfPoints[level - 1]));
            rpr.addNewSzCs().setVal(java.math.BigInteger.valueOf(halfPoints[level - 1]));

            styles.addStyle(new XWPFStyle(ct));
        }
    }

    // --- Display math protection ---

    private static final java.util.regex.Pattern MATH_PLACEHOLDER =
            java.util.regex.Pattern.compile("PPMATHBLOCK(\\d+)END");
    private static final java.util.regex.Pattern FENCE_LINE =
            java.util.regex.Pattern.compile("^ {0,3}(`{3,}|~{3,})");
    private static final java.util.regex.Pattern WHOLE_LINE_DISPLAY_MATH =
            java.util.regex.Pattern.compile("(?m)^[ \\t]{0,3}\\$\\$(?!\\$)([\\s\\S]+?)\\$\\$[ \\t]*$");
    private static final java.util.regex.Pattern CODE_SPAN_OR_DISPLAY_MATH =
            java.util.regex.Pattern.compile("(`+)(?:(?!\\1)[\\s\\S])+?\\1|\\$\\$(?!\\$)([\\s\\S]+?)\\$\\$");

    private final java.util.List<String> displayMathBlocks = new java.util.ArrayList<>();

    /**
     * Replaces display math ({@code $$ ... $$}), including formulas spread over several lines,
     * with opaque placeholders before the Markdown is parsed. Otherwise the parser splits a
     * multi-line block into separate text nodes (and may apply Markdown escapes/emphasis to
     * the LaTeX), so the exporter never sees a complete {@code $$...$$} pair. The placeholders
     * are turned back into equations by {@link #processTextWithMath}. Fenced code blocks and
     * inline code spans are left untouched. Call this on the Markdown source before parsing.
     */
    public String protectDisplayMath(String markdown) {
        if (markdown == null || !markdown.contains("$$")) return markdown;
        StringBuilder result = new StringBuilder(markdown.length());
        StringBuilder segment = new StringBuilder();
        String fence = null; // opening fence while inside a fenced code block
        int pos = 0;
        while (pos < markdown.length()) {
            int nl = markdown.indexOf('\n', pos);
            int end = nl < 0 ? markdown.length() : nl + 1;
            String line = markdown.substring(pos, end);
            pos = end;
            java.util.regex.Matcher fm = FENCE_LINE.matcher(line);
            if (fence != null) {
                result.append(line);
                if (fm.find() && fm.group(1).charAt(0) == fence.charAt(0)
                        && fm.group(1).length() >= fence.length()) {
                    fence = null;
                }
            } else if (fm.find()) {
                result.append(protectInSegment(segment.toString()));
                segment.setLength(0);
                fence = fm.group(1);
                result.append(line);
            } else {
                segment.append(line);
            }
        }
        result.append(protectInSegment(segment.toString()));
        return result.toString();
    }

    private String protectInSegment(String text) {
        if (!text.contains("$$")) return text;
        // Blocks that occupy whole lines become their own paragraph.
        java.util.regex.Matcher m = WHOLE_LINE_DISPLAY_MATH.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            displayMathBlocks.add(m.group(1).trim());
            String ph = "PPMATHBLOCK" + (displayMathBlocks.size() - 1) + "END";
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement("\n" + ph + "\n"));
        }
        m.appendTail(sb);
        // Any remaining $$...$$ (mid-line, in lists or quotes) is replaced in place.
        m = CODE_SPAN_OR_DISPLAY_MATH.matcher(sb.toString());
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            if (m.group(2) == null) {
                m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(m.group()));
            } else {
                displayMathBlocks.add(m.group(2).trim());
                String ph = "PPMATHBLOCK" + (displayMathBlocks.size() - 1) + "END";
                m.appendReplacement(out, ph);
            }
        }
        m.appendTail(out);
        return out.toString();
    }

    private void initMathTransformer() {
        try {
            InputStream xslStream = getClass().getResourceAsStream("/MML2OMML.XSL");
            if (xslStream != null) {
                // MML2OMML.XSL has complex XPath expressions that exceed Java's default limit
                System.setProperty("jdk.xml.xpathExprGrpLimit", "0");
                System.setProperty("jdk.xml.xpathExprOpLimit", "0");
                System.setProperty("jdk.xml.xpathTotalOpLimit", "0");
                TransformerFactory tf = TransformerFactory.newInstance();
                mml2ommlTransformer = tf.newTransformer(new StreamSource(xslStream));
                xslStream.close();
            }
        } catch (Exception e) {
            // Math conversion won't be available
            mml2ommlTransformer = null;
        }
    }

    /**
     * Exports the given commonmark document node to a DOCX file.
     */
    public void export(Node docNode, File outputFile) throws IOException {
        // Walk the AST
        Node child = docNode.getFirstChild();
        while (child != null) {
            processBlock(child);
            child = child.getNext();
        }

        // Write the document
        try (FileOutputStream fos = new FileOutputStream(outputFile)) {
            document.write(fos);
        }
        document.close();
    }

    private void processBlock(Node node) {
        if (node instanceof Heading heading) {
            processHeading(heading);
        } else if (node instanceof Paragraph para) {
            processParagraph(para);
        } else if (node instanceof FencedCodeBlock codeBlock) {
            processFencedCodeBlock(codeBlock);
        } else if (node instanceof IndentedCodeBlock codeBlock) {
            processIndentedCodeBlock(codeBlock);
        } else if (node instanceof BlockQuote quote) {
            processBlockQuote(quote);
        } else if (node instanceof BulletList list) {
            processBulletList(list);
        } else if (node instanceof OrderedList list) {
            processOrderedList(list);
        } else if (node instanceof ThematicBreak) {
            processThematicBreak();
        } else if (node instanceof TableBlock table) {
            processTable(table);
        } else if (node instanceof HtmlBlock htmlBlock) {
            processHtmlBlock(htmlBlock);
        } else {
            // Unknown block - try to process children
            Node child = node.getFirstChild();
            while (child != null) {
                processBlock(child);
                child = child.getNext();
            }
        }
    }

    private void processHeading(Heading heading) {
        XWPFParagraph para = document.createParagraph();
        String style;
        switch (heading.getLevel()) {
            case 1 -> style = "Heading1";
            case 2 -> style = "Heading2";
            case 3 -> style = "Heading3";
            case 4 -> style = "Heading4";
            case 5 -> style = "Heading5";
            case 6 -> style = "Heading6";
            default -> style = "Heading1";
        }
        para.setStyle(style);
        // Bookmark matching the id the HTML heading-anchor extension would generate,
        // so [text](#anchor) links can jump here.
        StringBuilder headingText = new StringBuilder();
        collectHeadingText(heading, headingText);
        String id = headingIds.generateId(headingText.toString());
        CTBookmark bm = para.getCTP().addNewBookmarkStart();
        bm.setId(BigInteger.valueOf(nextBookmarkId));
        bm.setName(bookmarkName(id));
        processInlineChildren(para, heading);
        para.getCTP().addNewBookmarkEnd().setId(BigInteger.valueOf(nextBookmarkId++));
    }

    private void processParagraph(Paragraph para) {
        // Check if this paragraph is a single image
        if (isSingleImage(para)) {
            processImageParagraph(para);
            return;
        }

        XWPFParagraph xpara = document.createParagraph();
        if (listLevel > 0) {
            applyListFormatting(xpara);
        }
        processInlineChildren(xpara, para);
    }

    private boolean isSingleImage(Paragraph para) {
        Node child = para.getFirstChild();
        if (!(child instanceof Image)) return false;
        return child.getNext() == null;
    }

    private void processImageParagraph(Paragraph para) {
        Image image = (Image) para.getFirstChild();
        XWPFParagraph xpara = document.createParagraph();
        xpara.setAlignment(ParagraphAlignment.CENTER);

        File imgFile = resolveImagePath(image.getDestination());
        if (imgFile != null && imgFile.exists()) {
            try {
                XWPFRun run = xpara.createRun();
                String filename = imgFile.getName().toLowerCase();
                int pictureType;
                if (filename.endsWith(".png")) {
                    pictureType = XWPFDocument.PICTURE_TYPE_PNG;
                } else if (filename.endsWith(".jpg") || filename.endsWith(".jpeg")) {
                    pictureType = XWPFDocument.PICTURE_TYPE_JPEG;
                } else if (filename.endsWith(".gif")) {
                    pictureType = XWPFDocument.PICTURE_TYPE_GIF;
                } else {
                    pictureType = XWPFDocument.PICTURE_TYPE_PNG;
                }
                addPictureWithNaturalSize(run, imgFile, pictureType, image);
            } catch (Exception e) {
                // Fall back to showing alt text
                XWPFRun run = xpara.createRun();
                run.setText("[" + image.getTitle() + "]");
            }
        } else {
            // Image not found - show alt text
            XWPFRun run = xpara.createRun();
            String alt = getTextContent(image);
            run.setText("[Image: " + (alt.isEmpty() ? image.getDestination() : alt) + "]");
            run.setItalic(true);
        }
    }

    /** Widest picture placed in the document: 6 inches fits Letter/A4 with 1" margins. */
    private static final long MAX_PICTURE_WIDTH_EMU = 6L * 914400;
    private static final long EMU_PER_PIXEL = 9525; // 96 DPI

    private static final long MAX_PICTURE_HEIGHT_EMU = 9L * 914400;

    /** Attributes from the {width=...} block, a child node of the image, or an empty map. */
    private static java.util.Map<String, String> imageAttributes(Image image) {
        for (Node c = image.getFirstChild(); c != null; c = c.getNext()) {
            if (c instanceof org.commonmark.ext.image.attributes.ImageAttributes ia) {
                return ia.getAttributes();
            }
        }
        return java.util.Collections.emptyMap();
    }

    /**
     * Converts a width/height value ("256", "256px", "50%", "2in") to EMU. Percentages are
     * relative to {@code percentBase}. Returns -1 if absent or unparseable.
     */
    private static long parseLength(String value, long percentBase) {
        if (value == null) return -1;
        String v = value.trim().toLowerCase();
        try {
            if (v.endsWith("%")) {
                double pct = Double.parseDouble(v.substring(0, v.length() - 1).trim());
                return pct > 0 ? Math.round(percentBase * pct / 100.0) : -1;
            }
            double mult = EMU_PER_PIXEL;
            if (v.endsWith("px")) v = v.substring(0, v.length() - 2);
            else if (v.endsWith("in")) { v = v.substring(0, v.length() - 2); mult = 914400; }
            else if (v.endsWith("cm")) { v = v.substring(0, v.length() - 2); mult = 914400 / 2.54; }
            else if (v.endsWith("pt")) { v = v.substring(0, v.length() - 2); mult = 12700; }
            double n = Double.parseDouble(v.trim());
            return n > 0 ? Math.round(n * mult) : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Adds the image to the run at its natural size (96 DPI), scaled down proportionally
     * if wider than the page text width. The aspect ratio always follows the image's own
     * pixel dimensions.
     */
    private void addPictureWithNaturalSize(XWPFRun run, File imgFile, int pictureType, Image image) throws Exception {
        if (imgFile.getName().toLowerCase().endsWith(".svg")) {
            addSvgFilePicture(run, imgFile, image);
            return;
        }
        long widthEmu = 5L * 914400;            // used only if the size cannot be read
        long heightEmu = (long) (widthEmu * 0.6);
        int[] px = readImagePixelSize(imgFile);
        if (px != null) {
            long[] size = sizeEmu(px[0], px[1], image);
            widthEmu = size[0];
            heightEmu = size[1];
        }
        try (InputStream is = new FileInputStream(imgFile)) {
            run.addPicture(is, pictureType, imgFile.getName(), (int) widthEmu, (int) heightEmu);
        }
    }

    /**
     * Picture size in EMU for an image of the given natural pixel size, honoring the
     * {width=...}/{height=...} attributes and the page width limit.
     */
    private static long[] sizeEmu(double pxW, double pxH, Image image) {
        java.util.Map<String, String> attrs = image == null
                ? java.util.Collections.emptyMap() : imageAttributes(image);
        long widthEmu = Math.round(pxW * EMU_PER_PIXEL);
        long heightEmu = Math.round(pxH * EMU_PER_PIXEL);
        double aspect = pxH / pxW;
        long reqW = parseLength(attrs.get("width"), MAX_PICTURE_WIDTH_EMU);
        long reqH = parseLength(attrs.get("height"), MAX_PICTURE_HEIGHT_EMU);
        if (reqW > 0 && reqH > 0) {
            widthEmu = reqW;
            heightEmu = reqH;
        } else if (reqW > 0) {
            widthEmu = reqW;
            heightEmu = Math.round(reqW * aspect);
        } else if (reqH > 0) {
            heightEmu = reqH;
            widthEmu = Math.round(reqH / aspect);
        }
        if (widthEmu > MAX_PICTURE_WIDTH_EMU) {
            heightEmu = heightEmu * MAX_PICTURE_WIDTH_EMU / widthEmu;
            widthEmu = MAX_PICTURE_WIDTH_EMU;
        }
        return new long[] {Math.max(widthEmu, 1), Math.max(heightEmu, 1)};
    }

    // ---- SVG support -------------------------------------------------------------------

    private static final java.util.regex.Pattern SVG_ROOT_TAG =
            java.util.regex.Pattern.compile("<svg\\b[^>]*>", java.util.regex.Pattern.CASE_INSENSITIVE);

    private static String svgAttr(String tag, String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\s" + name + "\\s*=\\s*([\"'])(.*?)\\1", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(tag);
        return m.find() ? m.group(2).trim() : null;
    }

    /** Converts an SVG length ("100", "10pt", "2in") to CSS pixels; -1 for missing, percentages, or junk. */
    private static double svgLengthToPx(String v) {
        if (v == null || v.isEmpty() || v.endsWith("%")) return -1;
        double mult = 1;
        String num = v;
        String lower = v.toLowerCase();
        String[] units = {"px", "pt", "pc", "mm", "cm", "in"};
        double[] mults = {1, 96.0 / 72, 16, 96 / 25.4, 96 / 2.54, 96};
        for (int i = 0; i < units.length; i++) {
            if (lower.endsWith(units[i])) {
                mult = mults[i];
                num = v.substring(0, v.length() - 2);
                break;
            }
        }
        try {
            double n = Double.parseDouble(num.trim());
            return n > 0 ? n * mult : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Natural size (CSS px) of an SVG document from its root tag: width/height, else viewBox. */
    private static double[] svgNaturalSize(String svgText) {
        java.util.regex.Matcher m = SVG_ROOT_TAG.matcher(svgText);
        if (!m.find()) return null;
        String tag = m.group();
        double w = svgLengthToPx(svgAttr(tag, "width"));
        double h = svgLengthToPx(svgAttr(tag, "height"));
        String vb = svgAttr(tag, "viewBox");
        double vbW = -1, vbH = -1;
        if (vb != null) {
            String[] parts = vb.trim().split("[\\s,]+");
            if (parts.length == 4) {
                try {
                    vbW = Double.parseDouble(parts[2]);
                    vbH = Double.parseDouble(parts[3]);
                } catch (NumberFormatException e) {
                    vbW = vbH = -1;
                }
            }
        }
        if (w > 0 && h > 0) return new double[] {w, h};
        if (vbW > 0 && vbH > 0) {
            if (w > 0) return new double[] {w, w * vbH / vbW};
            if (h > 0) return new double[] {h * vbW / vbH, h};
            return new double[] {vbW, vbH};
        }
        return null;
    }

    /** Embeds an .svg file: SVG for Word 2016+, with a rendered PNG fallback for other viewers. */
    private void addSvgFilePicture(XWPFRun run, File svgFile, Image image) throws Exception {
        String svgText = new String(java.nio.file.Files.readAllBytes(svgFile.toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        double[] dim = svgNaturalSize(svgText);
        if (dim == null) dim = new double[] {300, 150};
        dim[0] = Math.min(dim[0], 4000);
        dim[1] = Math.min(dim[1], 4000);
        byte[] png = renderSvgToPng(svgText, dim[0], dim[1]);
        if (png == null) throw new IOException("Could not rasterize " + svgFile.getName());
        long[] size = sizeEmu(dim[0], dim[1], image);
        addPictureWithSvg(run, png, svgText.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                svgFile.getName(), size[0], size[1]);
    }

    private int svgPartCounter = 1;

    /**
     * Adds a PNG picture, then attaches the SVG to the same picture using the Office 2016
     * {@code asvg:svgBlip} extension. Word 2016+ shows the SVG; older readers show the PNG.
     */
    private void addPictureWithSvg(XWPFRun run, byte[] png, byte[] svg, String name,
                                   long widthEmu, long heightEmu) throws Exception {
        XWPFPicture pic;
        try (ByteArrayInputStream in = new ByteArrayInputStream(png)) {
            pic = run.addPicture(in, XWPFDocument.PICTURE_TYPE_PNG, name, (int) widthEmu, (int) heightEmu);
        }
        org.apache.poi.openxml4j.opc.OPCPackage pkg = document.getPackage();
        org.apache.poi.openxml4j.opc.PackagePartName partName =
                org.apache.poi.openxml4j.opc.PackagingURIHelper.createPartName(
                        "/word/media/svg" + (svgPartCounter++) + ".svg");
        org.apache.poi.openxml4j.opc.PackagePart part = pkg.createPart(partName, "image/svg+xml");
        try (OutputStream out = part.getOutputStream()) {
            out.write(svg);
        }
        String rid = document.getPackagePart().addRelationship(partName,
                org.apache.poi.openxml4j.opc.TargetMode.INTERNAL,
                "http://schemas.openxmlformats.org/officeDocument/2006/relationships/image").getId();

        org.openxmlformats.schemas.drawingml.x2006.main.CTBlip blip =
                pic.getCTPicture().getBlipFill().getBlip();
        org.openxmlformats.schemas.drawingml.x2006.main.CTOfficeArtExtensionList extLst =
                blip.isSetExtLst() ? blip.getExtLst() : blip.addNewExtLst();
        org.openxmlformats.schemas.drawingml.x2006.main.CTOfficeArtExtension ext = extLst.addNewExt();
        ext.setUri("{96DAC541-7B7A-43D3-8B79-37D633B846F1}");
        XmlCursor c = ext.newCursor();
        try {
            c.toEndToken();
            c.beginElement(new javax.xml.namespace.QName(
                    "http://schemas.microsoft.com/office/drawing/2016/SVG/main", "svgBlip", "asvg"));
            c.insertNamespace("asvg", "http://schemas.microsoft.com/office/drawing/2016/SVG/main");
            c.insertAttributeWithValue(new javax.xml.namespace.QName(
                    "http://schemas.openxmlformats.org/officeDocument/2006/relationships", "embed", "r"), rid);
        } finally {
            c.dispose();
        }
    }

    /** Reads width and height in pixels without decoding the whole image; null if unreadable. */
    private static int[] readImagePixelSize(File file) {
        try (javax.imageio.stream.ImageInputStream in = javax.imageio.ImageIO.createImageInputStream(file)) {
            if (in == null) return null;
            java.util.Iterator<javax.imageio.ImageReader> readers = javax.imageio.ImageIO.getImageReaders(in);
            while (readers.hasNext()) {
                javax.imageio.ImageReader reader = readers.next();
                try {
                    reader.setInput(in);
                    int w = reader.getWidth(0);
                    int h = reader.getHeight(0);
                    if (w > 0 && h > 0) return new int[] {w, h};
                } finally {
                    reader.dispose();
                }
            }
        } catch (Exception e) {
            // fall through
        }
        return null;
    }

    private File resolveImagePath(String path) {
        if (path == null || path.isEmpty()) return null;
        if (path.startsWith("http://") || path.startsWith("https://")) return null;

        path = path.replace("%20", " ");
        File imgFile = new File(path);
        if (imgFile.isAbsolute()) return imgFile;

        if (sourceFile != null && sourceFile.getParentFile() != null) {
            return new File(sourceFile.getParentFile(), path);
        }
        return null;
    }

    private void processFencedCodeBlock(FencedCodeBlock codeBlock) {
        String literal = codeBlock.getLiteral();
        if (literal == null) return;

        // Check for mermaid diagrams
        String info = codeBlock.getInfo();
        if ("mermaid".equalsIgnoreCase(info)) {
            if (processMermaidBlock(literal)) {
                return; // Successfully rendered as image
            }
            // Fall through to code block rendering if mermaid fails
        }

        String[] lines = literal.split("\n");
        for (String line : lines) {
            XWPFParagraph para = document.createParagraph();
            para.setSpacingBefore(0);
            para.setSpacingAfter(0);
            // Indented with monospace font
            para.setIndentationLeft(720); // 0.5 inch in twips
            CTPPr ppr = para.getCTP().addNewPPr();
            CTShd shd = ppr.addNewShd();
            shd.setFill("F5F5F5");
            shd.setVal(STShd.CLEAR);
            XWPFRun run = para.createRun();
            run.setFontFamily("Courier New");
            run.setFontSize(10);
            run.setText(line);
        }
    }

    /**
     * Renders a mermaid diagram and embeds it as SVG (with a PNG fallback).
     * Returns true if successful.
     */
    private boolean processMermaidBlock(String mermaidCode) {
        try {
            RenderedSvg r = renderMermaid(mermaidCode);
            if (r == null || r.png == null || r.png.length == 0) return false;

            XWPFParagraph para = document.createParagraph();
            para.setAlignment(ParagraphAlignment.CENTER);
            XWPFRun run = para.createRun();

            // Natural size (96 DPI), shrunk to fit 6" x 8" if larger
            long[] size = sizeEmu(r.width, r.height, null);
            long maxHeightEmu = 8L * 914400;
            if (size[1] > maxHeightEmu) {
                size[0] = size[0] * maxHeightEmu / size[1];
                size[1] = maxHeightEmu;
            }
            if (r.svg != null) {
                addPictureWithSvg(run, r.png, r.svg.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        "mermaid_diagram.png", size[0], size[1]);
            } else {
                try (ByteArrayInputStream bais = new ByteArrayInputStream(r.png)) {
                    run.addPicture(bais, XWPFDocument.PICTURE_TYPE_PNG, "mermaid_diagram.png",
                            (int) size[0], (int) size[1]);
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Result of rendering in the WebView: PNG, optional SVG text, and natural size in CSS px. */
    private static final class RenderedSvg {
        byte[] png;
        String svg;
        double width;
        double height;
    }

    /** Render scale for PNGs; the picture is placed at 1/scale so it stays sharp. */
    private static final int RENDER_SCALE = 2;

    /** Extra WebView size beyond the content, cropped off after the snapshot. */
    private static final double VIEW_PADDING = 60;

    /**
     * Inlines computed styles as presentation attributes (Word's SVG renderer is unreliable
     * with CSS inside the file), removes {@code <style>}, pins the pixel size, and returns
     * "WxH\n" followed by the serialized SVG.
     */
    private static final String PREPARE_MERMAID_SVG_JS =
            "(function(){var s=document.querySelector('svg');if(!s)return '';"
            + "var vb=s.viewBox.baseVal;var r=s.getBoundingClientRect();"
            + "var w=vb&&vb.width?vb.width:r.width;var h=vb&&vb.height?vb.height:r.height;"
            + "var all=s.querySelectorAll('*');"
            + "var shape=['fill','fill-opacity','stroke','stroke-width','stroke-opacity','stroke-dasharray','stroke-linecap','stroke-linejoin'];"
            + "var font=['font-family','font-size','font-weight','font-style','text-anchor'];"
            + "for(var i=0;i<all.length;i++){var e=all[i];var t=e.tagName.toLowerCase();"
            + "if(t==='style'||t==='defs'||t==='title'||t==='desc'||t==='marker'||t==='lineargradient'||t==='stop')continue;"
            + "var cs=getComputedStyle(e);"
            + "if(t==='text'||t==='tspan'){for(var j=0;j<font.length;j++){e.setAttribute(font[j],cs.getPropertyValue(font[j]));}}"
            + "if(t!=='g'&&t!=='foreignobject'){for(var k=0;k<shape.length;k++){var v=cs.getPropertyValue(shape[k]);if(v)e.setAttribute(shape[k],v);}}"
            + "if(cs.opacity&&cs.opacity!=='1')e.setAttribute('opacity',cs.opacity);}"
            + "var st=s.querySelectorAll('style');for(var m=0;m<st.length;m++)st[m].parentNode.removeChild(st[m]);"
            + "s.removeAttribute('style');s.removeAttribute('class');s.setAttribute('width',w);s.setAttribute('height',h);"
            + "if(!s.getAttribute('xmlns'))s.setAttribute('xmlns','http://www.w3.org/2000/svg');"
            + "return w+'x'+h+'\\n'+new XMLSerializer().serializeToString(s);})()";

    private RenderedSvg renderMermaid(String mermaidCode) {
        return renderInWebView(buildMermaidHtml(mermaidCode), true, 0, 0);
    }

    /** Rasterizes an SVG document (loaded as an image, so scripts and external files are inert). */
    private byte[] renderSvgToPng(String svgText, double w, double h) {
        String uri = "data:image/svg+xml;base64,"
                + java.util.Base64.getEncoder().encodeToString(svgText.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String html = "<!DOCTYPE html><html><head><style>html,body{margin:0;padding:0;background:white;overflow:hidden}"
                + "img{display:block}</style></head><body><img src=\"" + uri + "\" width=\""
                + Math.round(w) + "\" height=\"" + Math.round(h) + "\"></body></html>";
        RenderedSvg r = renderInWebView(html, false, Math.ceil(w), Math.ceil(h));
        return r == null ? null : r.png;
    }

    /**
     * Loads the HTML in a JavaFX WebView and captures it as a PNG at {@link #RENDER_SCALE}x.
     * The WebView must sit in a shown window or its snapshot comes out blank, so it is shown
     * in a transparent stage placed off-screen. For mermaid, the size and SVG markup are read
     * from the rendered page; otherwise the given size is used. Returns null on failure.
     */
    private RenderedSvg renderInWebView(String html, boolean mermaid, double knownW, double knownH) {
        try {
            try {
                javafx.application.Platform.startup(() -> {});
            } catch (IllegalStateException e) {
                // Already initialized - this is fine
            }
            javafx.application.Platform.setImplicitExit(false);
        } catch (Exception e) {
            return null; // JavaFX not available
        }

        final RenderedSvg[] result = {null};
        final javafx.stage.Stage[] stageRef = {null};
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);

        javafx.application.Platform.runLater(() -> {
            try {
                javafx.scene.web.WebView webView = new javafx.scene.web.WebView();
                double startW = mermaid ? 800 : Math.max(knownW, 1);
                double startH = mermaid ? 600 : Math.max(knownH, 1);
                webView.setPrefSize(startW, startH);
                javafx.scene.web.WebEngine engine = webView.getEngine();

                javafx.stage.Stage stage = new javafx.stage.Stage(javafx.stage.StageStyle.TRANSPARENT);
                stageRef[0] = stage;
                stage.setX(-20000);
                stage.setY(-20000);
                stage.setScene(new javafx.scene.Scene(new javafx.scene.layout.StackPane(webView), startW, startH));
                stage.show();

                engine.getLoadWorker().stateProperty().addListener((obs, oldState, newState) -> {
                    if (newState == javafx.concurrent.Worker.State.SUCCEEDED) {
                        javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(
                                javafx.util.Duration.millis(mermaid ? 1500 : 300));
                        pause.setOnFinished(ev -> {
                            try {
                                RenderedSvg r = new RenderedSvg();
                                if (mermaid) {
                                    String out = String.valueOf(engine.executeScript(PREPARE_MERMAID_SVG_JS));
                                    int nl = out.indexOf('\n');
                                    if (nl < 0) {
                                        latch.countDown();
                                        return;
                                    }
                                    String[] d = out.substring(0, nl).split("x");
                                    r.width = Math.ceil(Double.parseDouble(d[0]));
                                    r.height = Math.ceil(Double.parseDouble(d[1]));
                                    r.svg = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + out.substring(nl + 1);
                                } else {
                                    r.width = knownW;
                                    r.height = knownH;
                                }
                                // Give the page spare room so WebView never needs a scrollbar,
                                // then crop the snapshot back to the content size.
                                double viewW = r.width + VIEW_PADDING;
                                double viewH = r.height + VIEW_PADDING;
                                webView.setPrefSize(viewW, viewH);
                                webView.resize(viewW, viewH);
                                stage.setWidth(viewW);
                                stage.setHeight(viewH);

                                javafx.animation.PauseTransition layoutPause =
                                        new javafx.animation.PauseTransition(javafx.util.Duration.millis(700));
                                layoutPause.setOnFinished(ev2 -> {
                                    try {
                                        javafx.scene.SnapshotParameters sp = new javafx.scene.SnapshotParameters();
                                        sp.setTransform(javafx.scene.transform.Transform.scale(RENDER_SCALE, RENDER_SCALE));
                                        sp.setFill(javafx.scene.paint.Color.WHITE);
                                        javafx.scene.image.WritableImage snapshot = webView.snapshot(sp, null);
                                        java.awt.image.BufferedImage full =
                                                javafx.embed.swing.SwingFXUtils.fromFXImage(snapshot, null);
                                        int cropW = (int) Math.min(full.getWidth(), Math.ceil(r.width * RENDER_SCALE));
                                        int cropH = (int) Math.min(full.getHeight(), Math.ceil(r.height * RENDER_SCALE));
                                        java.awt.image.BufferedImage buffered = full.getSubimage(0, 0, cropW, cropH);
                                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                                        javax.imageio.ImageIO.write(buffered, "png", baos);
                                        r.png = baos.toByteArray();
                                        result[0] = r;
                                    } catch (Exception ex) {
                                        // Snapshot failed
                                    }
                                    latch.countDown();
                                });
                                layoutPause.play();
                            } catch (Exception ex) {
                                latch.countDown();
                            }
                        });
                        pause.play();
                    } else if (newState == javafx.concurrent.Worker.State.FAILED) {
                        latch.countDown();
                    }
                });

                engine.loadContent(html);
            } catch (Exception e) {
                latch.countDown();
            }
        });

        try {
            latch.await(20, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        javafx.application.Platform.runLater(() -> {
            if (stageRef[0] != null) stageRef[0].close();
        });
        return result[0];
    }

    private String buildMermaidHtml(String mermaidCode) {
        String mermaidJs = com.glowingcat.aichat.WebResources.mermaidJs();
        // htmlLabels:false keeps labels as SVG <text>; Word's SVG renderer ignores foreignObject.
        return "<!DOCTYPE html><html><head>" +
                // overflow:hidden keeps WebView scrollbars out of the snapshot; display:block on the
                // SVG avoids the inline baseline gap that makes the page taller than the viewport.
                "<style>html, body { margin: 0; padding: 0; background: white; overflow: hidden; }" +
                ".mermaid { display: inline-block; } .mermaid svg { display: block; }</style>" +
                "<script>" + mermaidJs + "</script>" +
                "<script>mermaid.initialize({startOnLoad: true, theme: 'default', htmlLabels: false," +
                " flowchart: {htmlLabels: false}, class: {htmlLabels: false}});</script>" +
                "</head><body><div class=\"mermaid\">" +
                escapeHtml(mermaidCode) +
                "</div></body></html>";
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;")
                   .replace("<", "&lt;")
                   .replace(">", "&gt;")
                   .replace("\"", "&quot;");
    }

    private void processIndentedCodeBlock(IndentedCodeBlock codeBlock) {
        String literal = codeBlock.getLiteral();
        if (literal == null) return;
        String[] lines = literal.split("\n");
        for (String line : lines) {
            XWPFParagraph para = document.createParagraph();
            para.setSpacingBefore(0);
            para.setSpacingAfter(0);
            para.setIndentationLeft(720);
            XWPFRun run = para.createRun();
            run.setFontFamily("Courier New");
            run.setFontSize(10);
            run.setText(line);
        }
    }

    private void processBlockQuote(BlockQuote quote) {
        // Process children with indentation
        Node child = quote.getFirstChild();
        while (child != null) {
            if (child instanceof Paragraph para) {
                XWPFParagraph xpara = document.createParagraph();
                xpara.setIndentationLeft(720);
                xpara.setBorderLeft(Borders.SINGLE);
                CTPPr ppr = xpara.getCTP().isSetPPr() ? xpara.getCTP().getPPr() : xpara.getCTP().addNewPPr();
                CTPBdr bdr = ppr.isSetPBdr() ? ppr.getPBdr() : ppr.addNewPBdr();
                CTBorder left = bdr.isSetLeft() ? bdr.getLeft() : bdr.addNewLeft();
                left.setVal(STBorder.SINGLE);
                left.setSz(BigInteger.valueOf(12));
                left.setColor("999999");
                left.setSpace(BigInteger.valueOf(8));
                processInlineChildren(xpara, para);
            } else {
                processBlock(child);
            }
            child = child.getNext();
        }
    }

    private void processBulletList(BulletList list) {
        listLevel++;
        inOrderedList = false;
        Node item = list.getFirstChild();
        while (item != null) {
            processListItem(item);
            item = item.getNext();
        }
        listLevel--;
    }

    private void processOrderedList(OrderedList list) {
        listLevel++;
        inOrderedList = true;
        orderedItemNumber = list.getStartNumber();
        Node item = list.getFirstChild();
        while (item != null) {
            processListItem(item);
            orderedItemNumber++;
            item = item.getNext();
        }
        listLevel--;
    }

    private void processListItem(Node item) {
        Node child = item.getFirstChild();
        while (child != null) {
            if (child instanceof Paragraph para) {
                XWPFParagraph xpara = document.createParagraph();
                applyListFormatting(xpara);

                // Check for task list marker
                Node firstInline = para.getFirstChild();
                if (firstInline instanceof TaskListItemMarker marker) {
                    XWPFRun checkRun = xpara.createRun();
                    checkRun.setText(marker.isChecked() ? "☑ " : "☐ ");
                }

                processInlineChildren(xpara, para);
            } else if (child instanceof BulletList || child instanceof OrderedList) {
                processBlock(child);
            } else {
                processBlock(child);
            }
            child = child.getNext();
        }
    }

    private void applyListFormatting(XWPFParagraph para) {
        int indent = listLevel * 360; // twips per level
        para.setIndentationLeft(indent);
        para.setIndentationHanging(360);

        // Add bullet or number
        XWPFRun bulletRun = para.createRun();
        if (inOrderedList) {
            bulletRun.setText(orderedItemNumber + ".\t");
        } else {
            bulletRun.setText("•\t");
        }
    }

    private void processThematicBreak() {
        XWPFParagraph para = document.createParagraph();
        CTPPr ppr = para.getCTP().addNewPPr();
        CTPBdr bdr = ppr.addNewPBdr();
        CTBorder bottom = bdr.addNewBottom();
        bottom.setVal(STBorder.SINGLE);
        bottom.setSz(BigInteger.valueOf(6));
        bottom.setColor("AAAAAA");
        bottom.setSpace(BigInteger.valueOf(1));
    }

    /** Table width in twips: 6 inches, the same text width used for pictures. */
    private static final long TABLE_WIDTH_DXA = 8640;

    private void processTable(TableBlock tableBlock) {
        List<List<Node>> headerRows = new ArrayList<>();
        List<List<Node>> bodyRows = new ArrayList<>();
        List<TableCell.Alignment> alignments = new ArrayList<>();

        Node child = tableBlock.getFirstChild();
        while (child != null) {
            if (child instanceof TableHead head) {
                collectTableRows(head, headerRows, alignments);
            } else if (child instanceof TableBody body) {
                collectTableRows(body, bodyRows, alignments);
            }
            child = child.getNext();
        }

        int numCols = 0;
        for (List<Node> r : headerRows) numCols = Math.max(numCols, r.size());
        for (List<Node> r : bodyRows) numCols = Math.max(numCols, r.size());
        int totalRows = headerRows.size() + bodyRows.size();
        if (numCols == 0 || totalRows == 0) return;

        XWPFTable table = document.createTable(totalRows, numCols);

        // Full-width table with visible grid lines.
        CTTblPr tblPr = table.getCTTbl().getTblPr();
        if (tblPr == null) tblPr = table.getCTTbl().addNewTblPr();
        CTTblWidth tblWidth = tblPr.isSetTblW() ? tblPr.getTblW() : tblPr.addNewTblW();
        tblWidth.setW(BigInteger.valueOf(TABLE_WIDTH_DXA));
        tblWidth.setType(STTblWidth.DXA);
        // Fixed layout with explicit grid so Word does not collapse the columns.
        CTTblLayoutType layout = tblPr.isSetTblLayout() ? tblPr.getTblLayout() : tblPr.addNewTblLayout();
        layout.setType(STTblLayoutType.FIXED);
        CTTblGrid grid = table.getCTTbl().getTblGrid() != null ? table.getCTTbl().getTblGrid() : table.getCTTbl().addNewTblGrid();
        while (grid.sizeOfGridColArray() > 0) grid.removeGridCol(0);
        for (int c = 0; c < numCols; c++) {
            grid.addNewGridCol().setW(BigInteger.valueOf(TABLE_WIDTH_DXA / numCols));
        }
        table.setTopBorder(XWPFTable.XWPFBorderType.SINGLE, 4, 0, "808080");
        table.setBottomBorder(XWPFTable.XWPFBorderType.SINGLE, 4, 0, "808080");
        table.setLeftBorder(XWPFTable.XWPFBorderType.SINGLE, 4, 0, "808080");
        table.setRightBorder(XWPFTable.XWPFBorderType.SINGLE, 4, 0, "808080");
        table.setInsideHBorder(XWPFTable.XWPFBorderType.SINGLE, 4, 0, "808080");
        table.setInsideVBorder(XWPFTable.XWPFBorderType.SINGLE, 4, 0, "808080");
        table.setCellMargins(40, 80, 40, 80);

        BigInteger colWidth = BigInteger.valueOf(TABLE_WIDTH_DXA / numCols);
        int rowIndex = 0;
        for (int pass = 0; pass < 2; pass++) {
            boolean header = pass == 0;
            for (List<Node> cells : header ? headerRows : bodyRows) {
                XWPFTableRow tblRow = table.getRow(rowIndex++);
                if (header) tblRow.setRepeatHeader(true);
                for (int i = 0; i < numCols; i++) {
                    XWPFTableCell cell = tblRow.getCell(i);
                    CTTcPr tcPr = cell.getCTTc().isSetTcPr() ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
                    CTTblWidth tcW = tcPr.isSetTcW() ? tcPr.getTcW() : tcPr.addNewTcW();
                    tcW.setW(colWidth);
                    tcW.setType(STTblWidth.DXA);
                    if (header) {
                        CTShd shd = tcPr.isSetShd() ? tcPr.getShd() : tcPr.addNewShd();
                        shd.setFill("DDDDDD");
                        shd.setVal(STShd.CLEAR);
                    }
                    XWPFParagraph p = cell.getParagraphs().get(0);
                    applyCellAlignment(p, i < alignments.size() ? alignments.get(i) : null);
                    if (i < cells.size()) {
                        boolean savedBold = bold;
                        if (header) bold = true;
                        processInlineChildren(p, cells.get(i));
                        bold = savedBold;
                    }
                }
            }
        }
        // Keep following content from being merged into the table by Word.
        document.createParagraph();
    }

    private void collectTableRows(Node section, List<List<Node>> rows, List<TableCell.Alignment> alignments) {
        Node row = section.getFirstChild();
        while (row != null) {
            if (row instanceof TableRow) {
                List<Node> cells = new ArrayList<>();
                Node cell = row.getFirstChild();
                while (cell != null) {
                    if (cell instanceof TableCell tc) {
                        cells.add(tc);
                        if (alignments.size() < cells.size()) {
                            alignments.add(tc.getAlignment());
                        }
                    }
                    cell = cell.getNext();
                }
                rows.add(cells);
            }
            row = row.getNext();
        }
    }

    private void applyCellAlignment(XWPFParagraph para, TableCell.Alignment alignment) {
        if (alignment == null) return;
        switch (alignment) {
            case CENTER -> para.setAlignment(ParagraphAlignment.CENTER);
            case RIGHT -> para.setAlignment(ParagraphAlignment.RIGHT);
            default -> para.setAlignment(ParagraphAlignment.LEFT);
        }
    }

    private void processHtmlBlock(HtmlBlock htmlBlock) {
        // Render HTML blocks as plain text
        String literal = htmlBlock.getLiteral();
        if (literal != null && !literal.trim().isEmpty()) {
            // Strip HTML tags for plain text display
            String text = literal.replaceAll("<[^>]+>", "").trim();
            if (!text.isEmpty()) {
                XWPFParagraph para = document.createParagraph();
                XWPFRun run = para.createRun();
                run.setText(text);
            }
        }
    }

    // --- Inline processing ---

    private void processInlineChildren(XWPFParagraph para, Node parent) {
        Node child = parent.getFirstChild();
        while (child != null) {
            processInline(para, child);
            child = child.getNext();
        }
    }

    private void processInline(XWPFParagraph para, Node node) {
        if (node instanceof Text text) {
            processTextWithMath(para, text.getLiteral());
        } else if (node instanceof SoftLineBreak) {
            addTextRun(para, " ");
        } else if (node instanceof HardLineBreak) {
            XWPFRun run = para.createRun();
            run.addBreak();
        } else if (node instanceof Code code) {
            XWPFRun run = para.createRun();
            run.setFontFamily("Courier New");
            run.setFontSize(10);
            run.setText(code.getLiteral());
            applyInlineFormatting(run);
            // Light gray background for inline code
            CTRPr rpr = run.getCTR().isSetRPr() ? run.getCTR().getRPr() : run.getCTR().addNewRPr();
            CTShd shd = rpr.addNewShd();
            shd.setFill("F0F0F0");
            shd.setVal(STShd.CLEAR);
        } else if (node instanceof StrongEmphasis) {
            bold = true;
            processInlineChildren(para, node);
            bold = false;
        } else if (node instanceof Emphasis) {
            italic = true;
            processInlineChildren(para, node);
            italic = false;
        } else if (node instanceof Strikethrough) {
            strikethrough = true;
            processInlineChildren(para, node);
            strikethrough = false;
        } else if (node instanceof Ins) {
            underline = true;
            processInlineChildren(para, node);
            underline = false;
        } else if (node instanceof Link link) {
            String prevUrl = linkUrl;
            linkUrl = link.getDestination();
            processInlineChildren(para, link);
            linkUrl = prevUrl;
        } else if (node instanceof Image image) {
            processInlineImage(para, image);
        } else if (node instanceof HtmlInline htmlInline) {
            // Check for math delimiters or subscript/superscript
            String rawHtml = htmlInline.getLiteral();
            if (rawHtml != null) {
                String tag = rawHtml.trim().toLowerCase();
                if (tag.equals("<sub>")) {
                    subscript = true;
                } else if (tag.equals("</sub>")) {
                    subscript = false;
                } else if (tag.equals("<sup>")) {
                    superscript = true;
                } else if (tag.equals("</sup>")) {
                    superscript = false;
                } else if (EMOJI_IMG.matcher(rawHtml).find()) {
                    processEmojiImage(para, rawHtml);
                } else {
                    // Strip tags and output text
                    String text = rawHtml.replaceAll("<[^>]+>", "");
                    if (!text.isEmpty()) {
                        addTextRun(para, text);
                    }
                }
            }
        } else if (node instanceof TaskListItemMarker) {
            // Handled in processListItem
        } else {
            // Generic: process children
            processInlineChildren(para, node);
        }
    }

    private void processInlineImage(XWPFParagraph para, Image image) {
        File imgFile = resolveImagePath(image.getDestination());
        if (imgFile != null && imgFile.exists()) {
            try {
                XWPFRun run = para.createRun();
                String filename = imgFile.getName().toLowerCase();
                int pictureType;
                if (filename.endsWith(".png")) {
                    pictureType = XWPFDocument.PICTURE_TYPE_PNG;
                } else if (filename.endsWith(".jpg") || filename.endsWith(".jpeg")) {
                    pictureType = XWPFDocument.PICTURE_TYPE_JPEG;
                } else if (filename.endsWith(".gif")) {
                    pictureType = XWPFDocument.PICTURE_TYPE_GIF;
                } else {
                    pictureType = XWPFDocument.PICTURE_TYPE_PNG;
                }
                addPictureWithNaturalSize(run, imgFile, pictureType, image);
            } catch (Exception e) {
                XWPFRun run = para.createRun();
                run.setText("[" + getTextContent(image) + "]");
                run.setItalic(true);
            }
        } else {
            XWPFRun run = para.createRun();
            String alt = getTextContent(image);
            run.setText("[Image: " + (alt.isEmpty() ? image.getDestination() : alt) + "]");
            run.setItalic(true);
        }
    }

    private void addTextRun(XWPFParagraph para, String text) {
        if (text == null || text.isEmpty()) return;

        XWPFRun run;
        if (linkUrl != null && linkUrl.startsWith("#") && linkUrl.length() > 1) {
            // Internal link: w:hyperlink with an anchor pointing at a heading bookmark.
            CTHyperlink ctLink = para.getCTP().addNewHyperlink();
            ctLink.setAnchor(bookmarkName(linkUrl.substring(1)));
            run = new XWPFHyperlinkRun(ctLink, ctLink.addNewR(), para);
        } else if (linkUrl != null && !linkUrl.isEmpty()) {
            run = para.createHyperlinkRun(linkUrl);
        } else {
            run = para.createRun();
        }
        run.setText(text);
        applyInlineFormatting(run);

        if (linkUrl != null) {
            run.setColor("0366D6");
            run.setUnderline(UnderlinePatterns.SINGLE);
        }
    }

    private final org.commonmark.ext.heading.anchor.IdGenerator headingIds =
            org.commonmark.ext.heading.anchor.IdGenerator.builder().build();
    private int nextBookmarkId = 1;

    /** Word bookmark names must start with a letter or underscore, use only [A-Za-z0-9_], max 40 chars. */
    private static String bookmarkName(String anchor) {
        String name = "_" + anchor.replaceAll("[^A-Za-z0-9_]", "_");
        if (name.length() > 40) {
            name = name.substring(0, 31) + String.format("%09x", anchor.hashCode() & 0xfffffffL);
        }
        return name;
    }

    private static void collectHeadingText(Node node, StringBuilder sb) {
        for (Node c = node.getFirstChild(); c != null; c = c.getNext()) {
            if (c instanceof Text t) sb.append(t.getLiteral());
            else if (c instanceof Code code) sb.append(code.getLiteral());
            else collectHeadingText(c, sb);
        }
    }

    /**
     * Processes a text string, detecting inline math ($...$) and display math ($$...$$)
     * and converting them to OMML equations in the Word document.
     */
    private void processTextWithMath(XWPFParagraph para, String text) {
        if (text == null || text.isEmpty()) return;
        if (text.contains("PPMATHBLOCK")) {
            java.util.regex.Matcher pm = MATH_PLACEHOLDER.matcher(text);
            int last = 0;
            while (pm.find()) {
                processTextWithMath(para, text.substring(last, pm.start()));
                int idx = Integer.parseInt(pm.group(1));
                String latex = idx < displayMathBlocks.size() ? displayMathBlocks.get(idx) : null;
                if (latex != null && !insertMath(para, latex, true)) {
                    addTextRun(para, "$$" + latex + "$$");
                } else if (latex == null) {
                    addTextRun(para, pm.group());
                }
                last = pm.end();
            }
            processTextWithMath(para, text.substring(last));
            return;
        }
        if (mml2ommlTransformer == null || !text.contains("$")) {
            addTextRun(para, text);
            return;
        }

        int i = 0;
        int len = text.length();
        StringBuilder buffer = new StringBuilder();

        while (i < len) {
            if (text.charAt(i) == '$') {
                // Check for display math $$...$$
                if (i + 1 < len && text.charAt(i + 1) == '$') {
                    int end = text.indexOf("$$", i + 2);
                    if (end > i) {
                        // Flush buffered text
                        if (buffer.length() > 0) {
                            addTextRun(para, buffer.toString());
                            buffer.setLength(0);
                        }
                        String latex = text.substring(i + 2, end);
                        if (!insertMath(para, latex, true)) {
                            // Fallback: show as text
                            addTextRun(para, "$$" + latex + "$$");
                        }
                        i = end + 2;
                        continue;
                    }
                }
                // Check for inline math $...$
                int end = text.indexOf('$', i + 1);
                if (end > i) {
                    // Make sure it's not an empty match or escaped
                    String latex = text.substring(i + 1, end);
                    if (!latex.isEmpty() && !latex.contains("\n")) {
                        // Flush buffered text
                        if (buffer.length() > 0) {
                            addTextRun(para, buffer.toString());
                            buffer.setLength(0);
                        }
                        if (!insertMath(para, latex, false)) {
                            // Fallback: show as text
                            addTextRun(para, "$" + latex + "$");
                        }
                        i = end + 1;
                        continue;
                    }
                }
            }
            buffer.append(text.charAt(i));
            i++;
        }

        // Flush remaining text
        if (buffer.length() > 0) {
            addTextRun(para, buffer.toString());
        }
    }

    private void applyInlineFormatting(XWPFRun run) {
        if (bold) run.setBold(true);
        if (italic) run.setItalic(true);
        if (strikethrough) run.setStrikeThrough(true);
        if (underline) run.setUnderline(UnderlinePatterns.SINGLE);
        if (subscript) run.setSubscript(VerticalAlign.SUBSCRIPT);
        else if (superscript) run.setSubscript(VerticalAlign.SUPERSCRIPT);
    }

    // --- Emoji images (GitHub-custom shortcodes such as :shipit:) ---

    /** {@code <img class="emoji" ...>} tags emitted by MarkdownExtras for image-only shortcodes. */
    private static final java.util.regex.Pattern EMOJI_IMG = java.util.regex.Pattern.compile(
            "(?i)^\\s*<img\\b[^>]*\\bclass=\"emoji\"[^>]*>\\s*$");
    private static final java.util.regex.Pattern IMG_SRC =
            java.util.regex.Pattern.compile("(?i)\\bsrc=\"([^\"]+)\"");
    private static final java.util.regex.Pattern IMG_ALT =
            java.util.regex.Pattern.compile("(?i)\\balt=\"([^\"]*)\"");
    /** Emoji are placed at text height: 16 px = 12 pt. */
    private static final long EMOJI_SIZE_EMU = 16 * EMU_PER_PIXEL;
    private static final int MAX_EMOJI_BYTES = 2 * 1024 * 1024;

    /** Downloaded emoji images by URL; a null value records a failed download. */
    private final java.util.Map<String, byte[]> emojiCache = new java.util.HashMap<>();
    private java.net.http.HttpClient httpClient;

    /** Embeds an image-only emoji inline, falling back to its :shortcode: text if unavailable. */
    private void processEmojiImage(XWPFParagraph para, String rawHtml) {
        java.util.regex.Matcher src = IMG_SRC.matcher(rawHtml);
        java.util.regex.Matcher alt = IMG_ALT.matcher(rawHtml);
        String altText = alt.find() ? alt.group(1) : "";
        byte[] data = src.find() ? fetchEmoji(src.group(1).replace("&amp;", "&")) : null;
        int type = data == null ? -1 : pictureTypeOf(data);
        if (type > 0) {
            try (ByteArrayInputStream in = new ByteArrayInputStream(data)) {
                para.createRun().addPicture(in, type, "emoji", (int) EMOJI_SIZE_EMU, (int) EMOJI_SIZE_EMU);
                return;
            } catch (Exception e) {
                // fall back to text
            }
        }
        addTextRun(para, altText);
    }

    /** Downloads an https emoji image once per export; null if offline or not an image. */
    private byte[] fetchEmoji(String url) {
        if (emojiCache.containsKey(url)) return emojiCache.get(url);
        byte[] data = null;
        if (url.startsWith("https://")) {
            try {
                if (httpClient == null) {
                    httpClient = java.net.http.HttpClient.newBuilder()
                            .connectTimeout(java.time.Duration.ofSeconds(5))
                            .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
                            .build();
                }
                java.net.http.HttpRequest req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url))
                        .timeout(java.time.Duration.ofSeconds(10))
                        .header("User-Agent", "PurplePlatypus")
                        .GET().build();
                java.net.http.HttpResponse<byte[]> resp =
                        httpClient.send(req, java.net.http.HttpResponse.BodyHandlers.ofByteArray());
                if (resp.statusCode() == 200 && resp.body() != null
                        && resp.body().length > 0 && resp.body().length <= MAX_EMOJI_BYTES) {
                    data = resp.body();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                // offline or bad URL: fall back to text
            }
        }
        emojiCache.put(url, data);
        return data;
    }

    /** Picture type from the file signature, or -1 if not PNG/JPEG/GIF. */
    private static int pictureTypeOf(byte[] d) {
        if (d.length > 8 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') {
            return XWPFDocument.PICTURE_TYPE_PNG;
        }
        if (d.length > 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8) return XWPFDocument.PICTURE_TYPE_JPEG;
        if (d.length > 6 && d[0] == 'G' && d[1] == 'I' && d[2] == 'F') return XWPFDocument.PICTURE_TYPE_GIF;
        return -1;
    }

    // --- Math conversion ---

    /**
     * Converts a LaTeX math expression to OMML and inserts it into the paragraph.
     * Returns true if successful, false if math conversion is unavailable.
     */
    public boolean insertMath(XWPFParagraph para, String latex, boolean display) {
        if (mml2ommlTransformer == null) return false;

        try {
            // Convert LaTeX to MathML using SnuggleTeX
            SnuggleSession session = snuggleEngine.createSession();
            String input;
            if (display) {
                input = "\\[" + latex + "\\]";
            } else {
                input = "\\(" + latex + "\\)";
            }
            session.parseInput(new SnuggleInput(input));
            String mathml = session.buildXMLString();

            if (mathml == null || mathml.isEmpty()) return false;

            // Parse MathML
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            Document mathmlDoc = dbf.newDocumentBuilder().parse(
                    new org.xml.sax.InputSource(new StringReader(mathml)));

            // Transform MathML to OMML
            DOMResult result = new DOMResult();
            mml2ommlTransformer.transform(new DOMSource(mathmlDoc), result);

            // Serialize the OMML output to a string
            Document ommlDoc = (Document) result.getNode();
            javax.xml.transform.Transformer serializer = TransformerFactory.newInstance().newTransformer();
            serializer.setOutputProperty(javax.xml.transform.OutputKeys.OMIT_XML_DECLARATION, "yes");
            java.io.StringWriter sw = new java.io.StringWriter();
            serializer.transform(new DOMSource(ommlDoc),
                    new javax.xml.transform.stream.StreamResult(sw));
            String ommlXml = sw.toString();

            // Insert OMML into the paragraph using XmlCursor
            CTP ctp = para.getCTP();
            XmlObject ommlObj = XmlObject.Factory.parse(ommlXml);
            XmlCursor srcCursor = ommlObj.newCursor();
            srcCursor.toFirstContentToken();

            XmlCursor destCursor = ctp.newCursor();
            destCursor.toEndToken();

            srcCursor.copyXml(destCursor);

            srcCursor.close();
            destCursor.close();
            return true;
        } catch (Exception e) {
            // Math conversion failed - will fall back to text
        }
        return false;
    }

    // --- Utilities ---

    private String getTextContent(Node node) {
        StringBuilder sb = new StringBuilder();
        collectText(node, sb);
        return sb.toString();
    }

    private void collectText(Node node, StringBuilder sb) {
        if (node instanceof Text text) {
            sb.append(text.getLiteral());
        } else if (node instanceof Code code) {
            sb.append(code.getLiteral());
        } else if (node instanceof SoftLineBreak) {
            sb.append(" ");
        } else {
            Node child = node.getFirstChild();
            while (child != null) {
                collectText(child, sb);
                child = child.getNext();
            }
        }
    }
}
