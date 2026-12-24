package com.poolguide.app.vision

data class GuideLine(val x1:Float,val y1:Float,val x2:Float,val y2:Float,val color:Int,val width:Float=3.5f)
data class GuideResult(
    val lines:List<GuideLine> = emptyList(),
    val table:android.graphics.RectF?=null,
    val detectedBalls:Int=0,
    val message:String="Searching for table",
    val guidesReady:Boolean=false,
    val cueStickLine:GuideLine?=null,
    val pockets:List<ShotPoint> = emptyList(),
    val ballVelocities:List<BallVelocity> = emptyList(),
    val strategyMessage:String="Game state not verified",
    val solidCount:Int=0,
    val stripedCount:Int=0,
    val eightCount:Int=0,
    val cueCount:Int=0
)
