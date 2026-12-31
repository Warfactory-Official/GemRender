package dev.engine_room.flywheel.backend.glsl.error.lines;

public record TextLine(String msg) implements ErrorLine {
    public String build() {
        return this.msg;
    }
}
