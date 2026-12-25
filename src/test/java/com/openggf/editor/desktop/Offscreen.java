package com.openggf.editor.desktop;

import com.openggf.desktop.DesktopGlProfile;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryUtil;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.lwjgl.opengl.GL33.*;

/** A drawing surface without a window or a game, and pictures of what was drawn on it. */
final class Offscreen implements AutoCloseable {
    private final AutoCloseable context;
    private final int target, texture;
    final int width, height;

    Offscreen(int width, int height) { this(width, height, true); }

    /** Without a context of its own it draws in the one that is current, such as a running game's. */
    Offscreen(int width, int height, boolean own) {
        this.width = width;
        this.height = height;
        if (own) {
            var created = DesktopGlProfile.createSurfacelessContext(16, 16, true, false);
            context = created::close;
            GL.createCapabilities();
        } else context = () -> { };
        texture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0L);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        target = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, target);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
        assertTrue(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE);
    }

    void clear(int rgb) {
        glBindFramebuffer(GL_FRAMEBUFFER, target);
        glViewport(0, 0, width, height);
        glClearColor((rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f, 1);
        glClear(GL_COLOR_BUFFER_BIT);
    }

    BufferedImage picture() { return read(0, 0, width, height); }

    static BufferedImage read(int x, int y, int width, int height) {
        var pixels = MemoryUtil.memAlloc(width * height * 4);
        try {
            glPixelStorei(GL_PACK_ALIGNMENT, 1);
            glReadPixels(x, y, width, height, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
            var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            for (int row = 0; row < height; row++) for (int column = 0; column < width; column++) {
                int at = ((height - 1 - row) * width + column) * 4;
                image.setRGB(column, row, (pixels.get(at) & 255) << 16 | (pixels.get(at + 1) & 255) << 8 | pixels.get(at + 2) & 255);
            }
            return image;
        } finally { MemoryUtil.memFree(pixels); }
    }

    static void save(BufferedImage image, Path file) throws java.io.IOException {
        Files.createDirectories(file.getParent());
        ImageIO.write(image, "png", file.toFile());
    }

    @Override public void close() throws Exception {
        glDeleteFramebuffers(target);
        glDeleteTextures(texture);
        context.close();
    }
}
