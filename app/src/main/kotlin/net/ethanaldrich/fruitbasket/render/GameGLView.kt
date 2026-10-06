package net.ethanaldrich.fruitbasket.render

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.util.Log
import net.ethanaldrich.fruitbasket.core.CoreDisplay
import net.ethanaldrich.fruitbasket.emulation.FrameStore
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * The game picture (iOS `GameMetalView`): a GLES 3 surface that draws the newest [FrameStore]
 * frame at integer scale (or Fill), measured in device pixels, with GL_NEAREST sampling. The
 * rectangle comes from the display's base size, so SNES hi-res (512 wide) and interlaced (448
 * lines) frames fill the same rectangle as 256x224.
 *
 * Renders continuously at the display's vsync; a draw with no new frame just redraws the last
 * texture (cheap: one triangle).
 */
class GameGLView(context: Context, frames: FrameStore) : GLSurfaceView(context) {
    private val renderer = GameRenderer(frames)

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    var display: CoreDisplay?
        get() = renderer.display
        set(value) { renderer.display = value }

    var mode: ScaleMode
        get() = renderer.mode
        set(value) { renderer.mode = value }

    /** Horizontal pixel aspect (Mulberry's 4:3 TV option); 1 is square. */
    var par: Double
        get() = renderer.par
        set(value) { renderer.par = value }

    /** Reports the factor actually in use (main thread), for "Integer · N×" in Pause. */
    var onScale: ((Int) -> Unit)?
        get() = renderer.onScale
        set(value) { renderer.onScale = value }
}

private class GameRenderer(private val frames: FrameStore) : GLSurfaceView.Renderer {
    @Volatile var display: CoreDisplay? = null

    @Volatile var mode: ScaleMode = ScaleMode.INTEGER

    @Volatile var par: Double = 1.0

    @Volatile var onScale: ((Int) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var program = 0
    private var texture = 0
    private var texWidth = 0
    private var texHeight = 0
    private var shownGeneration = 0L
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var lastScale = -1

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = link(VERTEX, FRAGMENT)
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        texture = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        // A fresh context has no texture contents: upload the current frame again.
        texWidth = 0
        texHeight = 0
        shownGeneration = 0
        // The vertex shader makes a full-viewport triangle from gl_VertexID; GLES 3 still wants
        // a vertex array bound.
        val vao = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        GLES30.glBindVertexArray(vao[0])
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = width
        surfaceHeight = height
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        // Upload the newest picture, if there is one.
        shownGeneration = frames.read(shownGeneration) { pixels, w, h ->
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            if (w != texWidth || h != texHeight) {
                GLES30.glTexImage2D(
                    GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0,
                    GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels,
                )
                texWidth = w
                texHeight = h
            } else {
                GLES30.glTexSubImage2D(
                    GLES30.GL_TEXTURE_2D, 0, 0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels,
                )
            }
        }
        if (texWidth == 0) return

        val (nw, nh) = display?.logicalSize(texWidth, texHeight) ?: (texWidth to texHeight)
        val layout = PictureLayout.fit(nw, nh, par, surfaceWidth.toDouble(), surfaceHeight.toDouble(), mode)
        if (layout.scale != lastScale) {
            lastScale = layout.scale
            val scale = layout.scale
            onScale?.let { cb -> main.post { cb(scale) } }
        }
        val r = layout.rect
        // GL's viewport origin is bottom-left; the layout's is top-left.
        GLES30.glViewport(
            r.x.toInt(), surfaceHeight - (r.y + r.height).toInt(), r.width.toInt(), r.height.toInt(),
        )
        GLES30.glUseProgram(program)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun link(vs: String, fs: String): Int {
        fun compile(type: Int, src: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, src)
            GLES30.glCompileShader(s)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) Log.e("FruitBasket.gl", GLES30.glGetShaderInfoLog(s))
            return s
        }
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, compile(GLES30.GL_VERTEX_SHADER, vs))
        GLES30.glAttachShader(p, compile(GLES30.GL_FRAGMENT_SHADER, fs))
        GLES30.glLinkProgram(p)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) Log.e("FruitBasket.gl", GLES30.glGetProgramInfoLog(p))
        return p
    }

    companion object {
        /** One triangle covering the viewport; uv (0,0) is the frame's top-left pixel. */
        private const val VERTEX = """#version 300 es
out vec2 uv;
void main() {
    // p = (0,0), (2,0), (0,2): clip (-1,-1), (3,-1), (-1,3). Row 0 of the upload is the top.
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    uv = vec2(p.x, 1.0 - p.y);
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}
"""
        private const val FRAGMENT = """#version 300 es
precision mediump float;
in vec2 uv;
uniform sampler2D frame;
out vec4 color;
void main() {
    color = vec4(texture(frame, uv).rgb, 1.0);
}
"""
    }
}
