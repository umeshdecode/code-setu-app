package com.cargosetu.utils;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.Map;

/** QR codes as base64 PNG for PDF templates (UPI payment links now, e-invoice signed QR later). */
public final class QrCodes {

    private QrCodes() {
    }

    /** A Code 128 barcode (for the LR number), {@code width} x {@code height} pixels, or null. */
    public static String code128Base64(String text, int width, int height) {
        if (text == null || text.isBlank()) return null;
        try {
            BitMatrix m = new com.google.zxing.oned.Code128Writer().encode(text, BarcodeFormat.CODE_128, width, height,
                    Map.of(EncodeHintType.MARGIN, 4));
            return png(m);
        } catch (Exception e) {
            return null;
        }
    }

    private static String png(BitMatrix m) throws java.io.IOException {
        BufferedImage img = new BufferedImage(m.getWidth(), m.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < m.getWidth(); x++) {
            for (int y = 0; y < m.getHeight(); y++) {
                img.setRGB(x, y, m.get(x, y) ? 0x000000 : 0xFFFFFF);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /** A square black-on-white QR code of {@code size} pixels, or null if the text can't be encoded. */
    public static String pngBase64(String text, int size) {
        if (text == null || text.isBlank()) return null;
        try {
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size,
                    Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 1));
            BufferedImage img = new BufferedImage(m.getWidth(), m.getHeight(), BufferedImage.TYPE_INT_RGB);
            for (int x = 0; x < m.getWidth(); x++) {
                for (int y = 0; y < m.getHeight(); y++) {
                    img.setRGB(x, y, m.get(x, y) ? 0x000000 : 0xFFFFFF);
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (Exception e) {
            return null;
        }
    }
}
