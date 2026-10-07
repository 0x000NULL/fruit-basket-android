package net.ethanaldrich.fruitbasket.render

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.util.Log
import net.ethanaldrich.fruitbasket.core.CoreDisplay
import net.ethanaldrich.fruitbasket.core.CoreScreen
import net.ethanaldrich.fruitbasket.emulation.FrameStore
import net.ethanaldrich.fruitbasket.layout.Box
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * The game picture (iOS `GameMetalView`): a GLES 3 surface that draws the newest [FrameStore]
 * frame at integer scale (or Fill), measured in device pixels, with GL_NEAREST sampling. The
 * rectangle comes from the display's base size, so SNES hi-res (512 wide) and interlaced (448
 * lines) frames fill the same rectangle as 256x224. A multi-screen frame (Pear's two DS screens)
 * draws each screen in its own rectangle, laid out by [ScreenLayout], from its own part of the one
 * texture, and publishes the layout to [screenMap] for touch mapping.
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

    /** CORE-ABI v1.2 screens; empty for one-picture fruits. */
    var screens: List<CoreScreen>
        get() = renderer.screens
        set(value) { renderer.screens = value }

    var arrangement: ScreenArrangement
        get() = renderer.arrangement
        set(value) { renderer.arrangement = value }

    /** Receives the screen layout each frame (multi-screen fruits only). */
    var screenMap: ScreenMap?
        get() = renderer.screenMap
        set(value) { renderer.screenMap = value }

    /** Reports the factor actually in use (main thread), for "Integer · N×" in Pause. */
    var onScale: ((Int) -> Unit)?
        get() = renderer.onScale
        set(value) { renderer.onScale = value }
}

private class GameRenderer(private val frames: FrameStore) : GLSurfaceView.Renderer {
    @Volatile var display: CoreDisplay? = null

    @Volatile var mode: ScaleMode = ScaleMode.INTEGER

    @Volatile var par: Double = 1.0

    @Volatile var screens: List<CoreScreen> = emptyList()

    @Volatile var arrangement: ScreenArrangement = ScreenArrangement.STACKED

    @Volatile var screenMap: ScreenMap? = null

    @Volatile var onScale: ((Int) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var program = 0
    private var sourceUniform = 0
    private var texture = 0
    private var texWidth = 0
    private var texHeight = 0
    private var shownGeneration = 0L
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var lastScale = -1

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = link(VERTEX, FRAGMENT)
        sourceUniform = GLES30.glGetUniformLocation(program, "source")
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

        GLES30.glUseProgram(program)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        val screens = screens
        val scale: Int
        if (screens.size > 1) {
            // One draw per screen, each from its own part of the stacked frame.
            val layout = ScreenLayout.fit(screens, arrangement, surfaceWidth.toDouble(), surfaceHeight.toDouble(), mode)
            screenMap?.update(layout, surfaceWidth, surfaceHeight)
            val tw = texWidth.toFloat()
            val th = texHeight.toFloat()
            for (p in layout.placements) {
                val sc = p.screen
                draw(p.rect, sc.x / tw, sc.y / th, sc.width / tw, sc.height / th)
            }
            scale = layout.scale
        } else {
            val (nw, nh) = display?.logicalSize(texWidth, texHeight) ?: (texWidth to texHeight)
            val layout = PictureLayout.fit(nw, nh, par, surfaceWidth.toDouble(), surfaceHeight.toDouble(), mode)
            draw(layout.rect, 0f, 0f, 1f, 1f)
            scale = layout.scale
        }
        if (scale != lastScale) {
            lastScale = scale
            onScale?.let { cb -> main.post { cb(scale) } }
        }
    }

    /** Draws the texture part (normalised x, y, width, height) into `r`, surface pixels top-left. */
    private fun draw(r: Box, u: Float, v: Float, w: Float, h: Float) {
        if (r.width <= 0 || r.height <= 0) return
        // GL's viewport origin is bottom-left; the layout's is top-left.
        GLES30.glViewport(
            r.x.toInt(), surfaceHeight - (r.y + r.height).toInt(), r.width.toInt(), r.height.toInt(),
        )
        GLES30.glUniform4f(sourceUniform, u, v, w, h)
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
        /**
         * One triangle covering the viewport; uv (0,0) is the frame's top-left pixel. `source` is
         * the part of the texture to draw (x, y, width, height, normalised): the whole texture
         * for one-screen fruits, one screen of the stacked frame for Pear (one draw per screen).
         */
        private const val VERTEX = """#version 300 es
uniform vec4 source;
out vec2 uv;
void main() {
    // p = (0,0), (2,0), (0,2): clip (-1,-1), (3,-1), (-1,3). Row 0 of the upload is the top.
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    uv = source.xy + vec2(p.x, 1.0 - p.y) * source.zw;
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

/**
 * The latest screen layout of a multi-screen frame, from the GL thread to the stylus layer (the
 * main thread). Rects are kept in surface pixels with the surface size, so the stylus layer maps
 * its own coordinates through the same proportions.
 */
class ScreenMap {
    @Volatile private var state = Triple(ScreenLayout.EMPTY, 0, 0)

    val layout: ScreenLayout get() = state.first

    fun update(layout: ScreenLayout, width: Int, height: Int) {
        val s = state
        if (s.first != layout || s.second != width || s.third != height) state = Triple(layout, width, height)
    }

    /**
     * The touch screen's pixel under a point of a view of `viewWidth` x `viewHeight` that shows
     * the surface; with `clamp`, pinned to the screen's edge.
     */
    fun touchPixel(x: Float, y: Float, viewWidth: Float, viewHeight: Float, clamp: Boolean = false): Pair<Int, Int>? {
        val (layout, w, h) = state
        if (viewWidth <= 0 || viewHeight <= 0 || w <= 0 || h <= 0) return null
        return layout.touchPixel(x / viewWidth * w, y / viewHeight * h, clamp)
    }
}
