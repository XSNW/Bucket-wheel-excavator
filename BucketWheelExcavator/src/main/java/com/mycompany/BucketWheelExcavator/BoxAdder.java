package com.mycompany.BucketWheelExcavator;

import org.w3c.dom.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.IOException;
import java.nio.file.*;
import java.util.stream.Stream;

public class BoxAdder {
    private static final String SVG_NS = "http://www.w3.org/2000/svg";
    private static final String XMLNS_NS = "http://www.w3.org/2000/xmlns/";
    private static final String BOX_PAPER_DATA =
            "{\"isPaintingLayer\":true}";

    public static void main(String[] args) {
        if (args.length != 3) {
            System.err.println("Usage: java BoxAdder <input-folder> <output-folder> <size>");
            System.exit(1);
        }

        Path input = Paths.get(args[0]);
        Path output = Paths.get(args[1]);
        double size;

        try {
            size = Double.parseDouble(args[2]);
            if (!Double.isFinite(size) || size <= 0) {
                throw new IllegalArgumentException("Size must be a finite positive number.");
            }

            if (!Files.isDirectory(input)) {
                throw new IllegalArgumentException("Input path is not a folder: " + input);
            }

            Files.createDirectories(output);

            try (Stream<Path> files = Files.list(input)) {
                files.filter(Files::isRegularFile)
                     .filter(p -> p.getFileName().toString()
                                   .toLowerCase().endsWith(".svg"))
                     .forEach(file -> {
                         try {
                             process(file, output.resolve(file.getFileName()), size);
                         } catch (Exception e) {
                             System.err.println("Failed to process " + file + ": " + e.getMessage());
                         }
                     });
            }
        } catch (Exception e) {
            System.err.println(e.getMessage());
            System.exit(1);
        }
    }

    private static void process(Path input, Path output, double size) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);

        Document doc = factory.newDocumentBuilder().parse(input.toFile());
        Element svg = doc.getDocumentElement();

        if (!"svg".equals(svg.getLocalName())) {
            throw new IOException("Document root is not an SVG element");
        }

        double[] vb = readViewBox(svg);
        double viewX = vb[0], viewY = vb[1], viewWidth = vb[2], viewHeight = vb[3];

        // Center the original viewBox in the new square, without scaling its contents.
        double translateX = (size - viewWidth) / 2.0 - viewX;
        double translateY = (size - viewHeight) / 2.0 - viewY;

        svg.setAttribute("width", number(size));
        svg.setAttribute("height", number(size));
        svg.setAttribute("viewBox", "0,0," + number(size) + "," + number(size));

        // Move the original root children into a translated group.
        Element contents = doc.createElementNS(SVG_NS, "g");
        contents.setAttribute("transform",
                "translate(" + number(translateX) + "," + number(translateY) + ")");

        while (svg.hasChildNodes()) {
            Node child = svg.getFirstChild();
            svg.removeChild(child);
            contents.appendChild(child);
        }
        svg.appendChild(contents);

        // The rectangle is last, matching the example's placement in the SVG tree.
        Element box = doc.createElementNS(SVG_NS, "path");
        box.setAttribute("d", "M" + number(-translateX) + "," + number(size - translateY)
                + "v-" + number(size) + "h" + number(size)
                + "v" + number(size) + "z");
        box.setAttribute("fill-opacity", "0.00392");
        box.setAttribute("fill", "#000000");
        box.setAttribute("stroke", "none");
        box.setAttribute("stroke-width", "1");
        box.setAttributeNS(XMLNS_NS, "xmlns:data-paper-data", "urn:box-adder");
        box.setAttribute("data-paper-data", BOX_PAPER_DATA);
        contents.appendChild(box);

        TransformerFactory tf = TransformerFactory.newInstance();
        tf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        Transformer transformer = tf.newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transformer.setOutputProperty(OutputKeys.INDENT, "no");
        transformer.transform(new DOMSource(doc), new StreamResult(output.toFile()));
    }

    private static double[] readViewBox(Element svg) throws IOException {
        String value = svg.getAttribute("viewBox").trim();

        if (!value.isEmpty()) {
            String[] parts = value.split("[,\\s]+");
            if (parts.length != 4) {
                throw new IOException("Invalid viewBox: " + value);
            }
            double x = Double.parseDouble(parts[0]);
            double y = Double.parseDouble(parts[1]);
            double width = Double.parseDouble(parts[2]);
            double height = Double.parseDouble(parts[3]);
            if (width <= 0 || height <= 0) {
                throw new IOException("viewBox width and height must be positive");
            }
            return new double[]{x, y, width, height};
        }

        // If there is no viewBox, use numeric width and height as the coordinate extent.
        double width = parseLength(svg.getAttribute("width"));
        double height = parseLength(svg.getAttribute("height"));
        if (width <= 0 || height <= 0) {
            throw new IOException("SVG needs a viewBox or numeric width and height");
        }
        return new double[]{0, 0, width, height};
    }

    private static double parseLength(String value) throws IOException {
        String numeric = value.trim().replaceFirst(
                "(?i)(px|pt|pc|mm|cm|in)$", "");
        try {
            return Double.parseDouble(numeric);
        } catch (NumberFormatException e) {
            throw new IOException("Cannot use non-numeric SVG dimension: " + value, e);
        }
    }

    private static String number(double value) {
        if (value == Math.rint(value)) {
            return Long.toString((long) value);
        }
        return Double.toString(value);
    }
}
