package com.mes.ocr.form;

import boofcv.alg.drawing.FiducialRenderEngine;
import boofcv.alg.fiducial.square.FiducialSquareHammingGenerator;
import boofcv.factory.fiducial.ConfigHammingMarker;
import boofcv.factory.fiducial.HammingDictionary;
import boofcv.struct.image.GrayU8;
import georegression.struct.point.Point2D_F64;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * Угловые метки бланка — маркеры ArUco ({@link HammingDictionary#ARUCO_MIP_16h3}). Номер маркера —
 * 4 · номер листа + угол, поэтому по меткам видно и где у листа верх, и какой это лист (ADR 0010, 0011).
 */
public final class FormMarkers {

    public static final HammingDictionary DICTIONARY = HammingDictionary.ARUCO_MIP_16h3;

    /** Листов в бланке не больше: в словаре 250 маркеров, по четыре на лист. */
    public static final int MAX_PAGES = 62;

    private FormMarkers() {
    }

    /** Куда рисовать маркер: координаты от левого верхнего угла листа, пт; {@code gray} 0 — чёрный. */
    @FunctionalInterface
    public interface Canvas {
        void fill(double x, double y, double width, double height, double gray) throws IOException;
    }

    public static ConfigHammingMarker config() {
        return ConfigHammingMarker.loadDictionary(DICTIONARY);
    }

    /** Номер маркера в углу {@code corner} (0 — левый верхний, дальше по часовой) листа {@code page}. */
    public static int markerId(int page, int corner) {
        if (page < 0 || page >= MAX_PAGES) {
            throw new IllegalArgumentException("Лист бланка 0–" + (MAX_PAGES - 1) + ": " + page);
        }
        return page * 4 + corner;
    }

    /** Лист и угол по номеру маркера: {@code [лист, угол]}, или {@code null} для чужого маркера. */
    public static int[] pageAndCorner(long markerId) {
        if (markerId < 0 || markerId >= MAX_PAGES * 4L) {
            return null;
        }
        return new int[]{(int) (markerId / 4), (int) (markerId % 4)};
    }

    public static void draw(Canvas canvas, int page, int corner, double x, double y, double size) throws IOException {
        FiducialSquareHammingGenerator generator = new FiducialSquareHammingGenerator(config());
        generator.setRenderer(new CanvasEngine(canvas));
        generator.setMarkerWidth(size);
        generator.offsetX = x;
        generator.offsetY = y;
        try {
            generator.generate(markerId(page, corner));
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    /** Генератор BoofCV рисует маркер прямоугольниками — переводим их на холст. */
    private static final class CanvasEngine extends FiducialRenderEngine {
        private final Canvas canvas;
        private double gray;

        CanvasEngine(Canvas canvas) {
            this.canvas = canvas;
        }

        @Override
        public void init() {
        }

        @Override
        public void setGray(double value) {
            gray = value;
        }

        @Override
        public void rectangle(double x0, double y0, double x1, double y1) {
            try {
                canvas.fill(x0, y0, x1 - x0, y1 - y0, gray);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        /** Рамка маркера толщиной {@code thickness}. */
        @Override
        public void square(double x0, double y0, double width, double thickness) {
            rectangle(x0, y0, x0 + width, y0 + thickness);
            rectangle(x0, y0 + width - thickness, x0 + width, y0 + width);
            rectangle(x0, y0 + thickness, x0 + thickness, y0 + width - thickness);
            rectangle(x0 + width - thickness, y0 + thickness, x0 + width, y0 + width - thickness);
        }

        @Override
        public void circle(double cx, double cy, double radius) {
            throw new UnsupportedOperationException("В квадратных маркерах кругов нет");
        }

        @Override
        public void draw(GrayU8 image, double x0, double y0, double x1, double y1) {
            throw new UnsupportedOperationException("Маркеры ArUco рисуются прямоугольниками");
        }

        @Override
        public void inputToDocument(double x, double y, Point2D_F64 document) {
            document.setTo(x, y);
        }
    }
}
