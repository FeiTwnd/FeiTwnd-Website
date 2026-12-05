package cc.feitwnd.utils;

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
import java.util.Map;

/**
 * 二维码工具类（ZXing）
 * <p>
 * 只引入 zxing core：位矩阵转 PNG 在这里手写，避免再引入 javase 模块（它带来的 MatrixToImageWriter
 * 只做同样的事）。二维码固定为黑白、无透明通道，扫码识别率最高
 */
public class QrCodeUtil {

    /** 二维码四周留白（单位：模块），留白属于二维码规范的一部分，缺了会影响识别 */
    private static final int MARGIN = 2;

    private static final int BLACK = 0xFF000000;
    private static final int WHITE = 0xFFFFFFFF;

    private QrCodeUtil() {
    }

    /**
     * 将文本编码为 PNG 格式的二维码图片
     * <p>
     * 纠错级别取 M（约 15%）：分享链接通常是短 URL，M 级别足够抗污损，且不会把码点撑得太密
     * @param content 待编码内容，如分享链接，不能为空
     * @param size 输出图片边长（像素），建议 320-640
     * @return PNG 图片字节数组
     * @throws IllegalArgumentException 内容为空
     * @throws IllegalStateException 编码或图片写出失败
     */
    public static byte[] toPng(String content, int size) {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("二维码内容不能为空");
        }
        Map<EncodeHintType, Object> hints = Map.of(
                EncodeHintType.CHARACTER_SET, "UTF-8",
                EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN, MARGIN);
        try {
            BitMatrix matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints);
            BufferedImage image = new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < matrix.getHeight(); y++) {
                for (int x = 0; x < matrix.getWidth(); x++) {
                    image.setRGB(x, y, matrix.get(x, y) ? BLACK : WHITE);
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (WriterException | IOException e) {
            throw new IllegalStateException("二维码生成失败", e);
        }
    }
}
