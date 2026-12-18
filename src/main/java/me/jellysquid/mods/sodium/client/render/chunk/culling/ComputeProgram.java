package me.jellysquid.mods.sodium.client.render.chunk.culling;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL43C;

/** A compute program from its source. */
final class ComputeProgram {
    private static final Logger LOGGER = LogManager.getLogger(ComputeProgram.class);

    private final int handle;

    private ComputeProgram(int handle) {
        this.handle = handle;
    }

    /** Null, with the driver's log written out, when the source does not compile or link. */
    static ComputeProgram compile(String name, String source) {
        int shader = GL20C.glCreateShader(GL43C.GL_COMPUTE_SHADER);
        GL20C.glShaderSource(shader, source);
        GL20C.glCompileShader(shader);

        if (GL20C.glGetShaderi(shader, GL20C.GL_COMPILE_STATUS) == 0) {
            LOGGER.error("Compute shader {} did not compile: {}", name, GL20C.glGetShaderInfoLog(shader));
            GL20C.glDeleteShader(shader);
            return null;
        }

        int program = GL20C.glCreateProgram();
        GL20C.glAttachShader(program, shader);
        GL20C.glLinkProgram(program);
        GL20C.glDeleteShader(shader);

        if (GL20C.glGetProgrami(program, GL20C.GL_LINK_STATUS) == 0) {
            LOGGER.error("Compute shader {} did not link: {}", name, GL20C.glGetProgramInfoLog(program));
            GL20C.glDeleteProgram(program);
            return null;
        }

        return new ComputeProgram(program);
    }

    int uniform(String name) {
        return GL20C.glGetUniformLocation(this.handle, name);
    }

    void use() {
        GL20C.glUseProgram(this.handle);
    }

    void delete() {
        GL20C.glDeleteProgram(this.handle);
    }
}
