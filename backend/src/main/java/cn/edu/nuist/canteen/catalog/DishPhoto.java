package cn.edu.nuist.canteen.catalog;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

record DishPhoto(String photoId, byte[] photo) {
    private static final int MAX_EDGE = 960;

    static DishPhoto from(MultipartFile file) {
        if (file == null) return null;
        if (file.isEmpty() || file.getSize() > 5 * 1024 * 1024) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择 5 MB 以内的非空图片");
        }
        try (var input = new MemoryCacheImageInputStream(file.getInputStream())) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalid();
            var reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!"JPEG".equalsIgnoreCase(format) && !"PNG".equalsIgnoreCase(format)) throw invalid();
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width > 10000 || height > 10000 || (long) width * height > 24_000_000) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片分辨率过大，请缩小后上传");
                }
                var params = reader.getDefaultReadParam();
                int sample = Math.max(1, Math.max(width, height) / MAX_EDGE);
                params.setSourceSubsampling(sample, sample, 0, 0);
                return encode(reader.read(0, params));
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException e) {
            throw invalid();
        }
    }

    private static DishPhoto encode(BufferedImage source) throws IOException {
        double scale = Math.min(1, (double) MAX_EDGE / Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
        var rgb = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var graphics = rgb.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(source, 0, 0, width, height, Color.WHITE, null);
        } finally {
            graphics.dispose();
        }
        var output = new ByteArrayOutputStream();
        ImageIO.write(rgb, "jpg", output);
        return new DishPhoto(UUID.randomUUID().toString(), output.toByteArray());
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择有效的 JPG 或 PNG 图片");
    }
}
