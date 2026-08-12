package ru.nc777.kartnitsa.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import ru.nc777.kartnitsa.domain.CodeFormat

object BarcodeGenerator {
    fun generate(value: String, format: CodeFormat, width: Int = 1200, height: Int = if(format==CodeFormat.QR_CODE) 900 else 420): ImageBitmap {
        val zxing = when(format) { CodeFormat.CODE_128->BarcodeFormat.CODE_128; CodeFormat.EAN_13->BarcodeFormat.EAN_13; CodeFormat.QR_CODE->BarcodeFormat.QR_CODE }
        val matrix: BitMatrix = MultiFormatWriter().encode(value, zxing, width, height, mapOf(com.google.zxing.EncodeHintType.MARGIN to 1))
        val pixels=IntArray(width*height)
        for(y in 0 until height) for(x in 0 until width) pixels[y*width+x]=if(matrix[x,y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        return Bitmap.createBitmap(pixels,width,height,Bitmap.Config.RGB_565).asImageBitmap()
    }
}
