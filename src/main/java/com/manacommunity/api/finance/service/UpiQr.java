package com.manacommunity.api.finance.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** The UPI payment request printed as a QR on an invoice: the society's UPI ID, the amount and the invoice number. */
public final class UpiQr {

    private UpiQr() {
    }

    public static String payload(String upiId, String payeeName, BigDecimal amount, String note) {
        StringBuilder uri = new StringBuilder("upi://pay?pa=").append(encode(upiId));
        if (payeeName != null && !payeeName.isBlank()) {
            uri.append("&pn=").append(encode(payeeName));
        }
        if (amount != null && amount.signum() > 0) {
            uri.append("&am=").append(amount.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
        }
        uri.append("&cu=INR");
        if (note != null && !note.isBlank()) {
            uri.append("&tn=").append(encode(note));
        }
        return uri.toString();
    }

    /** A black-and-white PNG of the code, {@code size} pixels square. */
    public static byte[] png(String text, int size) {
        try {
            BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size,
                    Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 1));
            BufferedImage image = new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_INT_RGB);
            for (int x = 0; x < matrix.getWidth(); x++) {
                for (int y = 0; y < matrix.getHeight(); y++) {
                    image.setRGB(x, y, matrix.get(x, y) ? 0x000000 : 0xFFFFFF);
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (WriterException | IOException e) {
            throw new IllegalStateException("Could not draw the payment QR", e);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value.trim(), StandardCharsets.UTF_8).replace("+", "%20");
    }
}
