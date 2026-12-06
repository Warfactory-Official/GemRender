package com.wf.gemrender.vector;

import java.awt.Shape;

/**
 * One filled region in document units. {@code kind}: 0 solid, 1 linear, 2 radial. {@code argb} is the
 * solid colour, or white carrying only the opacity for a gradient. {@code grad} maps document space to
 * gradient space: {@code u = g0 x + g1 y + g2}, {@code v = g3 x + g4 y + g5}; linear reads {@code u},
 * radial reads the focal-ray parameter of (u, v); {@code fx, fy} = focus in the same normalised space.
 */
record Fill(Shape shape, int kind, int argb, int[] palette, int spread, double[] grad, double fx, double fy) {
    static final int SOLID = 0;
    static final int LINEAR = 1;
    static final int RADIAL = 2;
}
