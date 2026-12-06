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
package com.wf.gemrender.vendor.jsvg.nodes;

import java.awt.*;
import java.awt.geom.Point2D;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.wf.gemrender.vendor.jsvg.animation.AnimationPeriod;
import com.wf.gemrender.vendor.jsvg.attributes.Coordinate;
import com.wf.gemrender.vendor.jsvg.attributes.Overflow;
import com.wf.gemrender.vendor.jsvg.attributes.value.LengthValue;
import com.wf.gemrender.vendor.jsvg.geometry.size.Unit;
import com.wf.gemrender.vendor.jsvg.nodes.container.CommonInnerViewContainer;
import com.wf.gemrender.vendor.jsvg.nodes.filter.Filter;
import com.wf.gemrender.vendor.jsvg.nodes.prototype.spec.Category;
import com.wf.gemrender.vendor.jsvg.nodes.prototype.spec.ElementCategories;
import com.wf.gemrender.vendor.jsvg.nodes.prototype.spec.PermittedContent;
import com.wf.gemrender.vendor.jsvg.nodes.text.Text;
import com.wf.gemrender.vendor.jsvg.parser.impl.AttributeNode;
import com.wf.gemrender.vendor.jsvg.renderer.MeasureContext;
import com.wf.gemrender.vendor.jsvg.renderer.animation.AnimationState;
import com.wf.gemrender.vendor.jsvg.view.FloatSize;
import com.wf.gemrender.vendor.jsvg.view.ViewBox;

@ElementCategories({Category.Container, Category.Structural})
@PermittedContent(
    categories = {Category.Animation, Category.Descriptive, Category.Shape, Category.Structural, Category.Gradient},
    /*
     * <altGlyphDef>, <color-profile>, <cursor>, <font>, <font-face>, <foreignObject>, <script>,
     * <switch>
     */
    anyOf = {Anchor.class, ClipPath.class, Filter.class, Image.class, Mask.class, Marker.class, Pattern.class,
            Style.class, Text.class, View.class}
)
public final class SVG extends CommonInnerViewContainer {
    public static final String TAG = "svg";

    private static final @NotNull Coordinate<LengthValue> TOP_LEVEL_TRANSFORM_ORIGIN = new Coordinate<>(
            Unit.PERCENTAGE_WIDTH.valueOf(50),
            Unit.PERCENTAGE_WIDTH.valueOf(50));
    private static final float FALLBACK_WIDTH = 300;
    private static final float FALLBACK_HEIGHT = 150;

    private boolean isTopLevel;
    private AnimationPeriod animationPeriod;

    @Override
    public @NotNull String tagName() {
        return TAG;
    }

    public boolean isTopLevel() {
        return isTopLevel;
    }

    public @NotNull AnimationPeriod animationPeriod() {
        return animationPeriod;
    }

    @Override
    public void build(@NotNull AttributeNode attributeNode) {
        isTopLevel = attributeNode.element().parent() == null;
        super.build(attributeNode);
        animationPeriod = attributeNode.document().animationPeriod();
    }

    @Override
    protected @NotNull Point2D outerLocation(@NotNull MeasureContext context) {
        if (isTopLevel) return new Point(0, 0);
        return super.outerLocation(context);
    }

    @Override
    public @NotNull Coordinate<LengthValue> transformOrigin() {
        if (isTopLevel) return TOP_LEVEL_TRANSFORM_ORIGIN;
        return super.transformOrigin();
    }

    @Override
    protected @NotNull Overflow defaultOverflow() {
        return Overflow.Hidden;
    }

    public @NotNull FloatSize sizeForTopLevel(@Nullable ViewBox outerViewBox, float em, float ex) {
        // Use a viewport of size 100x100 to interpret percentage values as raw pixels.
        FloatSize size = outerViewBox != null ? outerViewBox.size() : new FloatSize(100, 100);
        MeasureContext topLevelContext = MeasureContext.createInitial(size, em, ex, AnimationState.NO_ANIMATION);
        return new FloatSize(
                width.orElseIfUnspecified(viewBox != null ? viewBox.width : FALLBACK_WIDTH)
                        .resolve(topLevelContext),
                height.orElseIfUnspecified(viewBox != null ? viewBox.height : FALLBACK_HEIGHT)
                        .resolve(topLevelContext));
    }
}
