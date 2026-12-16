/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.mycompany.BucketWheelExcavator;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.Arrays;

import javax.imageio.ImageIO;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

public class ImagesToPdf {

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("Usage: java PdfProgram <source-path> <pdf-name> <destination-path>");
            return;
        }

        String pdfName = args[1];
        if (!pdfName.toLowerCase().endsWith(".pdf")) {
            pdfName += ".pdf";
        }

        Path destination = Paths.get(args[2]);
        Files.createDirectories(destination);
        Path outputFile = destination.resolve(pdfName);

        File folder = new File(args[0]);
        File[] images = folder.listFiles(file -> {
            String name = file.getName().toLowerCase();
            return file.isFile()
                    && (name.endsWith(".jpg") || name.endsWith(".jpeg"));
        });

        if (images == null || images.length == 0) {
            System.out.println("No JPG or JPEG images found in that folder.");
            return;
        }

        Arrays.sort(images, (a, b) -> naturalCompare(a.getName(), b.getName()));

        try (PDDocument document = new PDDocument()) {
            for (File imageFile : images) {
                BufferedImage image = ImageIO.read(imageFile);
                if (image == null) {
                    System.out.println("Skipping unreadable image: "
                            + imageFile.getName());
                    continue;
                }

                image = applyExifOrientation(image, imageFile);

                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                ImageIO.write(image, "jpg", bytes);
                PDImageXObject pdfImage = PDImageXObject.createFromByteArray(
                        document, bytes.toByteArray(), imageFile.getName()
                );

                PDPage page = new PDPage(PDRectangle.LETTER);
                document.addPage(page);

                float margin = 36;
                float pageWidth = page.getMediaBox().getWidth();
                float pageHeight = page.getMediaBox().getHeight();
                float scale = Math.min(
                        (pageWidth - 2 * margin) / pdfImage.getWidth(),
                        (pageHeight - 2 * margin) / pdfImage.getHeight()
                );

                float width = pdfImage.getWidth() * scale;
                float height = pdfImage.getHeight() * scale;
                float x = (pageWidth - width) / 2;
                float y = (pageHeight - height) / 2;

                try (PDPageContentStream stream
                        = new PDPageContentStream(document, page)) {
                    stream.drawImage(pdfImage, x, y, width, height);
                }
            }

            document.save(outputFile.toFile());
        }

        System.out.println("Created " + outputFile);
    }

    private static BufferedImage applyExifOrientation(
            BufferedImage source, File file) {
        int orientation = 1;

        try {
            Metadata metadata = ImageMetadataReader.readMetadata(file);
            ExifIFD0Directory directory
                    = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);

            if (directory != null
                    && directory.containsTag(
                            ExifIFD0Directory.TAG_ORIENTATION)) {
                orientation = directory.getInt(
                        ExifIFD0Directory.TAG_ORIENTATION);
            }
        } catch (Exception ignored) {
            // If there is no readable orientation tag, leave the image as-is.
        }

        int sourceWidth = source.getWidth();
        int sourceHeight = source.getHeight();
        boolean swapDimensions = orientation >= 5 && orientation <= 8;

        int outputWidth = swapDimensions ? sourceHeight : sourceWidth;
        int outputHeight = swapDimensions ? sourceWidth : sourceHeight;
        BufferedImage corrected = new BufferedImage(
                outputWidth, outputHeight, BufferedImage.TYPE_INT_RGB
        );

        for (int y = 0; y < sourceHeight; y++) {
            for (int x = 0; x < sourceWidth; x++) {
                int destX;
                int destY;

                switch (orientation) {
                    case 2:
                        destX = sourceWidth - 1 - x;
                        destY = y;
                        break;
                    case 3:
                        destX = sourceWidth - 1 - x;
                        destY = sourceHeight - 1 - y;
                        break;
                    case 4:
                        destX = x;
                        destY = sourceHeight - 1 - y;
                        break;
                    case 5:
                        destX = y;
                        destY = x;
                        break;
                    case 6:
                        destX = sourceHeight - 1 - y;
                        destY = x;
                        break;
                    case 7:
                        destX = sourceHeight - 1 - y;
                        destY = sourceWidth - 1 - x;
                        break;
                    case 8:
                        destX = y;
                        destY = sourceWidth - 1 - x;
                        break;
                    default:
                        destX = x;
                        destY = y;
                        break;
                }

                corrected.setRGB(destX, destY, source.getRGB(x, y));
            }
        }

        return corrected;
    }

    private static int naturalCompare(String a, String b) {
        int i = 0;
        int j = 0;

        while (i < a.length() && j < b.length()) {
            char ca = a.charAt(i);
            char cb = b.charAt(j);

            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int startA = i;
                int startB = j;

                while (i < a.length() && Character.isDigit(a.charAt(i))) {
                    i++;
                }
                while (j < b.length() && Character.isDigit(b.charAt(j))) {
                    j++;
                }

                String numberA = a.substring(startA, i).replaceFirst("^0+(?!$)", "");
                String numberB = b.substring(startB, j).replaceFirst("^0+(?!$)", "");

                int result = Integer.compare(numberA.length(), numberB.length());
                if (result == 0) {
                    result = numberA.compareTo(numberB);
                }
                if (result != 0) {
                    return result;
                }
            } else {
                int result = Character.compare(
                        Character.toLowerCase(ca), Character.toLowerCase(cb)
                );
                if (result != 0) {
                    return result;
                }

                i++;
                j++;
            }
        }

        return Integer.compare(a.length(), b.length());
    }

}
