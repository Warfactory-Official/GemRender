package com.wf.gemrender.vector;

import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;

/** Raster fallback: {@code image} pixels placed by {@code toDoc} (pixel -> document units). */
record Island(BufferedImage image, AffineTransform toDoc) {
}
