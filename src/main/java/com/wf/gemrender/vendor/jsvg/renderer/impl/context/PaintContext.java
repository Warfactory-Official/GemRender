/*
 * MIT License
 *
 * Copyright (c) 2021-2026 Jannis Weis
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of this software and
 * associated documentation files (the "Software"), to deal in the Software without restriction,
 * including without limitation the rights to use, copy, modify, merge, publish, distribute,
 * sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all copies or
 * substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT
 * NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
 * NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM,
 * DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 *
 */
package com.wf.gemrender.vendor.jsvg.renderer.impl.context;


import java.awt.*;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.wf.gemrender.vendor.jsvg.animation.value.AnimatedColor;
import com.wf.gemrender.vendor.jsvg.attributes.Animatable;
import com.wf.gemrender.vendor.jsvg.attributes.FillRule;
import com.wf.gemrender.vendor.jsvg.attributes.Inherited;
import com.wf.gemrender.vendor.jsvg.attributes.PaintOrder;
import com.wf.gemrender.vendor.jsvg.attributes.value.PercentageValue;
import com.wf.gemrender.vendor.jsvg.geometry.size.Percentage;
import com.wf.gemrender.vendor.jsvg.nodes.prototype.Mutator;
import com.wf.gemrender.vendor.jsvg.paint.SVGPaint;
import com.wf.gemrender.vendor.jsvg.paint.impl.AwtSVGPaint;
import com.wf.gemrender.vendor.jsvg.paint.impl.PredefinedPaints;
import com.wf.gemrender.vendor.jsvg.paint.impl.RGBColor;
import com.wf.gemrender.vendor.jsvg.parser.impl.AttributeNode;

public final class PaintContext implements Mutator<PaintContext> {

    public final @Nullable SVGPaint color;
    public final @Nullable SVGPaint fillPaint;
    public final @Nullable SVGPaint strokePaint;

    public final @NotNull PercentageValue opacity;
    public final @Nullable PercentageValue fillOpacity;
    public final @Nullable PercentageValue strokeOpacity;

    public final @Nullable PaintOrder paintOrder;

    public final @Nullable StrokeContext strokeContext;
    public final @Nullable FillRule fillRule;

    public PaintContext(@Nullable SVGPaint color, @Nullable SVGPaint fillPaint, @Nullable PercentageValue fillOpacity,
            @Nullable SVGPaint strokePaint, @Nullable PercentageValue strokeOpacity, @NotNull PercentageValue opacity,
            @Nullable PaintOrder paintOrder,
            @Nullable StrokeContext strokeContext, @Nullable FillRule fillRule) {
        this.color = color;
        this.fillPaint = fillPaint;
        this.strokePaint = strokePaint;
        this.fillOpacity = fillOpacity;
        this.strokeOpacity = strokeOpacity;
        this.opacity = opacity;
        this.paintOrder = paintOrder;
        // Avoid creating unnecessary intermediate contexts during painting.
        this.strokeContext = strokeContext == null || strokeContext.isTrivial() ? null : strokeContext;
        this.fillRule = fillRule;
    }

    public @NotNull PaintContext withOpacity(@NotNull PercentageValue replacement) {
        return new PaintContext(color, fillPaint, fillOpacity, strokePaint, strokeOpacity, replacement, paintOrder,
                strokeContext, fillRule);
    }

    public static @NotNull PaintContext createDefault(@NotNull SVGPaint currentColor) {
        return new PaintContext(
                currentColor,
                PredefinedPaints.DEFAULT_PAINT, Percentage.ONE,
                PredefinedPaints.NONE, Percentage.ONE, Percentage.ONE,
                PaintOrder.NORMAL,
                StrokeContext.createDefault(),
                FillRule.Nonzero);
    }

    public static @NotNull PaintContext parse(@NotNull AttributeNode attributeNode) {
        return new PaintContext(
                parseColorAttribute(attributeNode),
                attributeNode.getPaint("fill", Inherited.YES, Animatable.YES),
                attributeNode.getPercentage("fill-opacity", Inherited.YES, Animatable.YES),
                attributeNode.getPaint("stroke", Inherited.YES, Animatable.YES),
                attributeNode.getPercentage("stroke-opacity", Inherited.YES, Animatable.YES),
                attributeNode.getPercentage("opacity", Percentage.ONE, Inherited.NO, Animatable.YES),
                PaintOrder.parse(attributeNode),
                StrokeContext.parse(attributeNode),
                FillRule.parse(attributeNode));
    }

    private static @Nullable SVGPaint parseColorAttribute(@NotNull AttributeNode attributeNode) {
        Color c = attributeNode.getColor("color", null);
        if (c == null) return null;
        AnimatedColor animatedColor = attributeNode.getAnimatedColor("color", new RGBColor(c));
        if (animatedColor != null) return animatedColor;
        return new AwtSVGPaint(c);
    }

    public @NotNull PaintContext derive(@NotNull PaintContext context) {
        return new PaintContext(
                SVGPaint.derive(color, context.color),
                SVGPaint.derive(fillPaint, context.fillPaint),
                context.fillOpacity != null ? context.fillOpacity : fillOpacity,
                SVGPaint.derive(strokePaint, context.strokePaint),
                context.strokeOpacity != null ? context.strokeOpacity : strokeOpacity,
                opacity.multiply(context.opacity),
                context.paintOrder != null ? context.paintOrder : paintOrder,
                strokeContext != null
                        ? strokeContext.derive(context.strokeContext)
                        : context.strokeContext,
                context.fillRule != null && context.fillRule != FillRule.Inherit
                        ? context.fillRule
                        : this.fillRule);
    }

    @Override
    public @NotNull PaintContext mutate(@NotNull PaintContext element) {
        return element.derive(this);
    }

    @Override
    public String toString() {
        return "PaintContext{" +
                "color=" + color +
                ", fillPaint=" + fillPaint +
                ", strokePaint=" + strokePaint +
                ", opacity=" + opacity +
                ", fillOpacity=" + fillOpacity +
                ", strokeOpacity=" + strokeOpacity +
                ", strokeContext=" + strokeContext +
                ", paintOrder=" + paintOrder +
                ", fillRule=" + fillRule +
                '}';
    }
}
