// 从电视截图里解出二维码内容，供 auth-test.mjs 模拟“扫码”。
// 用法：java -cp <zxing core.jar> tools/QrDecode.java screenshot.png
import com.google.zxing.BinaryBitmap;
import com.google.zxing.NotFoundException;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

public class QrDecode {
    public static void main(String[] args) throws Exception {
        BufferedImage img = ImageIO.read(new File(args[0]));
        if (img == null) {
            System.err.println("无法读取图片：" + args[0]);
            System.exit(2);
        }
        int[] px = img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
        var source = new RGBLuminanceSource(img.getWidth(), img.getHeight(), px);
        try {
            System.out.println(new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText());
        } catch (NotFoundException e) {
            System.err.println("未识别到二维码");
            System.exit(2);
        }
    }
}
