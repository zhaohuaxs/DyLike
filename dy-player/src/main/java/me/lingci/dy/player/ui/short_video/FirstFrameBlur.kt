package me.lingci.dy.player.ui.short_video

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 短视频首帧模糊背景的像素实现。
 *
 * 首帧先缩到最长边 [CAPTURE_MAX_DIMENSION] 的小图，再做多轮可分离盒式模糊近似高斯，
 * 最后叠一层静态毛玻璃质感（轻度去饱和 + 半透明白色雾面罩）；
 * 计算量只有几千像素，切视频时一次性完成，播放期间零额外开销。
 */
object FirstFrameBlur {

    const val CAPTURE_MAX_DIMENSION = 128
    const val DEFAULT_PASSES = 3
    /** 毛玻璃雾面罩颜色：白色 */
    const val FROST_TINT_COLOR = -0x1
    /** 毛玻璃雾面罩不透明度：过低没有雾面感，过高会盖掉视频本身的色彩倾向 */
    const val FROST_TINT_ALPHA = 0.16f
    /** 毛玻璃饱和度保留系数：轻度去饱和，降低背景抢眼程度 */
    const val FROST_SATURATION = 0.78f

    private const val ALPHA_MASK = -0x1000000

    /** 按原始宽高比计算捕获尺寸：最长边不超过 [maxDimension]。 */
    fun captureSize(
        width: Int,
        height: Int,
        maxDimension: Int = CAPTURE_MAX_DIMENSION
    ): Pair<Int, Int> {
        if (width <= 0 || height <= 0 || maxDimension <= 0) return 1 to 1
        val scale = maxDimension.toFloat() / max(width, height)
        return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
    }

    /** 模糊半径随捕获小图短边缩放，保证不同比例视频的模糊观感接近。 */
    fun blurRadius(width: Int, height: Int): Int = max(1, min(width, height) / 10)

    /** 将已缩小到捕获尺寸的位图转为毛玻璃背景位图；来源位图仍由调用方回收。 */
    fun buildFrostedBackground(source: Bitmap): Bitmap? {
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) return null
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val blurred = blurArgb(pixels, width, height, blurRadius(width, height))
        val frosted = frostArgb(blurred)
        return try {
            Bitmap.createBitmap(frosted, width, height, Bitmap.Config.ARGB_8888)
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * 对 ARGB 像素执行 [passes] 轮「横向 + 纵向」盒式模糊；三次迭代已足够接近高斯分布。
     * 边界按边缘像素钳制，输出统一置为不透明，避免放大后四周发黑。
     */    fun blurArgb(
        pixels: IntArray,
        width: Int,
        height: Int,
        radius: Int,
        passes: Int = DEFAULT_PASSES
    ): IntArray {
        require(width > 0 && height > 0) { "invalid size: ${width}x$height" }
        val count = width * height
        require(pixels.size >= count) { "pixels shorter than $count" }
        var src = IntArray(count) { pixels[it] or ALPHA_MASK }
        if (radius <= 0 || passes <= 0) return src
        val dst = IntArray(count)
        repeat(passes) {
            blurHorizontal(src, dst, width, height, radius)
            blurVertical(dst, src, width, height, radius)
        }
        return src
    }

    /**
     * 静态毛玻璃质感：先按亮度轻度去饱和，再向雾面罩颜色混合。
     * 纯像素变换，不依赖 RenderEffect，旧系统也能得到一致的雾面观感。
     */
    fun frostArgb(
        pixels: IntArray,
        tintColor: Int = FROST_TINT_COLOR,
        tintAlpha: Float = FROST_TINT_ALPHA,
        saturation: Float = FROST_SATURATION
    ): IntArray {
        val tintR = (tintColor shr 16) and 0xFF
        val tintG = (tintColor shr 8) and 0xFF
        val tintB = tintColor and 0xFF
        val alpha = tintAlpha.coerceIn(0f, 1f)
        val keep = saturation.coerceIn(0f, 1f)
        return IntArray(pixels.size) { index ->
            val p = pixels[index]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val luma = 0.299f * r + 0.587f * g + 0.114f * b
            val sr = luma + (r - luma) * keep
            val sg = luma + (g - luma) * keep
            val sb = luma + (b - luma) * keep
            val fr = (sr + (tintR - sr) * alpha).roundToInt().coerceIn(0, 255)
            val fg = (sg + (tintG - sg) * alpha).roundToInt().coerceIn(0, 255)
            val fb = (sb + (tintB - sb) * alpha).roundToInt().coerceIn(0, 255)
            ALPHA_MASK or (fr shl 16) or (fg shl 8) or fb
        }
    }

    private fun blurHorizontal(src: IntArray, dst: IntArray, width: Int, height: Int, radius: Int) {
        val window = radius * 2 + 1
        for (y in 0 until height) {
            val row = y * width
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -radius..radius) {
                val p = src[row + i.coerceIn(0, width - 1)]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
            }
            for (x in 0 until width) {
                dst[row + x] = ALPHA_MASK or
                    ((rSum / window) shl 16) or
                    ((gSum / window) shl 8) or
                    (bSum / window)
                val remove = src[row + (x - radius).coerceIn(0, width - 1)]
                val add = src[row + (x + radius + 1).coerceIn(0, width - 1)]
                rSum += ((add shr 16) and 0xFF) - ((remove shr 16) and 0xFF)
                gSum += ((add shr 8) and 0xFF) - ((remove shr 8) and 0xFF)
                bSum += (add and 0xFF) - (remove and 0xFF)
            }
        }
    }

    private fun blurVertical(src: IntArray, dst: IntArray, width: Int, height: Int, radius: Int) {
        val window = radius * 2 + 1
        for (x in 0 until width) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -radius..radius) {
                val p = src[i.coerceIn(0, height - 1) * width + x]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
            }
            for (y in 0 until height) {
                dst[y * width + x] = ALPHA_MASK or
                    ((rSum / window) shl 16) or
                    ((gSum / window) shl 8) or
                    (bSum / window)
                val remove = src[(y - radius).coerceIn(0, height - 1) * width + x]
                val add = src[(y + radius + 1).coerceIn(0, height - 1) * width + x]
                rSum += ((add shr 16) and 0xFF) - ((remove shr 16) and 0xFF)
                gSum += ((add shr 8) and 0xFF) - ((remove shr 8) and 0xFF)
                bSum += (add and 0xFF) - (remove and 0xFF)
            }
        }
    }
}
