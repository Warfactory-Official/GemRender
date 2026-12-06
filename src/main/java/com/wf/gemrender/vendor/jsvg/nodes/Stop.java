/*
 * MIT License
 *
 * Copyright (c) 2021-2025 Jannis Weis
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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.wf.gemrender.vendor.jsvg.geometry.path.BezierPathCommand;
import com.wf.gemrender.vendor.jsvg.geometry.path.PathParser;
import com.wf.gemrender.vendor.jsvg.geometry.size.Percentage;
import com.wf.gemrender.vendor.jsvg.nodes.animation.Animate;
import com.wf.gemrender.vendor.jsvg.nodes.animation.Set;
import com.wf.gemrender.vendor.jsvg.nodes.prototype.spec.Category;
import com.wf.gemrender.vendor.jsvg.nodes.prototype.spec.ElementCategories;
import com.wf.gemrender.vendor.jsvg.nodes.prototype.spec.PermittedContent;
import com.wf.gemrender.vendor.jsvg.parser.PaintParser;
import com.wf.gemrender.vendor.jsvg.parser.impl.AttributeNode;
import com.wf.gemrender.vendor.jsvg.util.ColorUtil;

@ElementCategories(Category.Gradient)
@PermittedContent(
    anyOf = {Animate.class, Set.class}
)
public final class Stop extends AbstractSVGNode {
    public static final String TAG = "stop";

    private @NotNull Color color = PaintParser.DEFAULT_COLOR;
    private Percentage offset;
    private @Nullable BezierPathCommand path;

    @Override
    public @NotNull String tagName() {
        return TAG;
    }

    public @NotNull Color color() {
        return color;
    }

    public @NotNull Percentage offset() {
        return offset;
    }

    public @Nullable BezierPathCommand bezierCommand() {
        return path;
    }

    @Override
    public void build(@NotNull AttributeNode attributeNode) {
        super.build(attributeNode);
        Color c = attributeNode.getColor("stop-color");
        float opacity = attributeNode.getPercentage("stop-opacity", new Percentage(c.getAlpha() / 255f)).value();
        color = ColorUtil.withAlpha(c, opacity);
        offset = attributeNode.getPercentage("offset", Percentage.ZERO);
        String pathData = attributeNode.getValue("path");
        path = pathData != null ? new PathParser(pathData).parseMeshCommand() : null;
    }

    @Override
    public String toString() {
        return "Stop{" +
                "color=" + color +
                ", offset=" + offset +
                '}';
    }
}
