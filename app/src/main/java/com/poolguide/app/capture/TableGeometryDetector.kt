package com.poolguide.app.capture

data class TableDetection(val left: Float, val top: Float, val right: Float, val bottom: Float, val confidence: Float)
data class TableScanDiagnostics(val detection: TableDetection?, val sampleWidth: Int, val sampleHeight: Int, val greenPercent: Float, val meanRed: Int, val meanGreen: Int, val meanBlue: Int, val reason: String)

object TableGeometryDetector {
    fun detect(width: Int, height: Int, pixels: IntArray): TableDetection? = diagnose(width, height, pixels).detection
    fun diagnose(width: Int, height: Int, pixels: IntArray): TableScanDiagnostics {
        if (width < 8 || height < 8 || pixels.size < width * height) return TableScanDiagnostics(null,width,height,0f,0,0,0,"BAD FRAME")
        val rows=IntArray(height); val cols=IntArray(width); var hits=0
        var sr=0L; var sg=0L; var sb=0L; val count=width*height
        for(y in 0 until height) for(x in 0 until width) {
            val c=pixels[y*width+x]; val r=(c ushr 16) and 255; val g=(c ushr 8) and 255; val b=c and 255
            sr+=r; sg+=g; sb+=b
            if(g>=28 && g-r>=5 && g-b>=2 && g.toFloat()>=r*1.08f && g.toFloat()>=b*1.025f) { rows[y]++; cols[x]++; hits++ }
        }
        val gp=hits*100f/count; val mr=(sr/count).toInt(); val mg=(sg/count).toInt(); val mb=(sb/count).toInt()
        fun out(d:TableDetection?,why:String)=TableScanDiagnostics(d,width,height,gp,mr,mg,mb,why)
        if(hits<count*0.025f) return out(null,"LOW GREEN")
        val rt=(width*0.045f).toInt().coerceAtLeast(2); val ct=(height*0.045f).toInt().coerceAtLeast(2)
        val top=rows.indexOfFirst{it>=rt}; val bottom=rows.indexOfLast{it>=rt}; val left=cols.indexOfFirst{it>=ct}; val right=cols.indexOfLast{it>=ct}
        if(left<0||top<0||right<=left||bottom<=top) return out(null,"NO BOUNDS")
        val w=right-left+1; val h=bottom-top+1; val aspect=w.toFloat()/h; val area=w.toFloat()*h/count
        if(w<width*0.22f||h<height*0.12f||aspect !in 1.10f..2.70f||area !in 0.045f..0.92f) return out(null,"SHAPE")
        val confidence=(0.35f+(hits.toFloat()/count)*1.1f).coerceIn(0.35f,0.90f)
        return out(TableDetection(left.toFloat()/width,top.toFloat()/height,(right+1).toFloat()/width,(bottom+1).toFloat()/height,confidence),"CANDIDATE")
    }
}
