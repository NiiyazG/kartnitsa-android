package ru.nc777.kartnitsa.camera

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.max

/**
 * Поиск границ карточки на изображении и перспективная обрезка.
 * Возвращает 4 угла в порядке: TL, TR, BR, BL.
 */
object CardEdgeDetector {

    private const val MIN_AREA_RATIO = 0.05

    /** Находит 4 угла карточки (TL, TR, BR, BL) либо null, если контур не найден. */
    fun detectCorners(bitmap: Bitmap): List<Point>? {
        val src = Mat()
        val gray = Mat()
        val edges = Mat()
        val contours = ArrayList<MatOfPoint>()
        var best: MatOfPoint2f? = null
        var bestArea = 0.0
        try {
            Utils.bitmapToMat(bitmap, src)
            Imgproc.cvtColor(src, gray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
            Imgproc.Canny(gray, edges, 75.0, 200.0)
            val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(7.0, 7.0))
            Imgproc.dilate(edges, edges, kernel)
            kernel.release()

            Imgproc.findContours(edges, contours, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
            val frameArea = src.rows() * src.cols().toDouble()
            val minArea = frameArea * MIN_AREA_RATIO

            for (contour in contours) {
                val pts = MatOfPoint2f(*contour.toArray())
                val peri = Imgproc.arcLength(pts, true)
                val approx = MatOfPoint2f()
                Imgproc.approxPolyDP(pts, approx, 0.02 * peri, true)
                pts.release()
                if (approx.total() == 4L) {
                    val area = Imgproc.contourArea(approx)
                    if (area > bestArea && area > minArea) {
                        bestArea = area
                        best?.release()
                        best = approx
                    } else {
                        approx.release()
                    }
                } else {
                    approx.release()
                }
                contour.release()
            }
            return best?.toList()?.let(::orderCorners)
        } finally {
            src.release()
            gray.release()
            edges.release()
        }
    }

    /** Обрезает карточку по углам через перспективную коррекцию. */
    fun crop(bitmap: Bitmap, corners: List<Point>): Bitmap {
        val src = Mat()
        val result = Mat()
        try {
            Utils.bitmapToMat(bitmap, src)
            val (tl, tr, br, bl) = corners
            val width = max(dist(tl, tr), dist(bl, br))
            val height = max(dist(tl, bl), dist(tr, br))
            val w = width.coerceAtLeast(1.0)
            val h = height.coerceAtLeast(1.0)

            val srcQuad = MatOfPoint2f(tl, tr, br, bl)
            val dstQuad = MatOfPoint2f(Point(0.0, 0.0), Point(w, 0.0), Point(w, h), Point(0.0, h))
            val transform = Imgproc.getPerspectiveTransform(srcQuad, dstQuad)
            Imgproc.warpPerspective(src, result, transform, Size(w, h))
            srcQuad.release()
            dstQuad.release()
            transform.release()

            val out = Bitmap.createBitmap(result.cols(), result.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(result, out)
            return out
        } finally {
            src.release()
            result.release()
        }
    }

    /** Сортирует углы в порядке TL, TR, BR, BL. */
    fun orderCorners(points: List<Point>): List<Point> {
        val sortedBySum = points.sortedBy { it.x + it.y }
        val topLeft = sortedBySum.first()
        val bottomRight = sortedBySum.last()
        val remaining = sortedBySum.subList(1, 3)
        val topRight = remaining.minBy { it.y - it.x }
        val bottomLeft = remaining.maxBy { it.y - it.x }
        return listOf(topLeft, topRight, bottomRight, bottomLeft)
    }

    private fun dist(a: Point, b: Point): Double = hypot(a.x - b.x, a.y - b.y)
}
