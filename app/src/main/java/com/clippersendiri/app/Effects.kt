package com.clippersendiri.app
import java.io.File

val sfxNames = listOf("Mati", "Auto", "Whoosh", "Pop", "Boom", "Ding", "Riser", "Laser", "Koin", "Drum", "Glitch", "Boing", "Klik", "Bel")
val transNames = listOf("Mati", "Auto", "Fade", "Flash", "Zoom", "Blur", "Glitch", "Hitam putih", "Geser", "Guncang", "Putar", "Zoom akhir")
val bgmNames = listOf("Mati", "Auto", "Santai", "Semangat", "Dramatis", "File sendiri", "Lo-fi", "EDM", "8-bit", "Detak tegang", "Piano", "Ambient", "Ceria")
private val hot = listOf("!", "gila", "wow", "parah", "kaget", "marah", "banget")
private val dark = listOf("sedih", "takut", "mati", "rahasia", "bahaya", "ternyata")
private val funny = listOf("lucu", "ketawa", "haha", "wkwk", "ngakak")

/** Keyword based: 0 santai, 1 semangat, 2 dramatis, 3 lucu */
fun mood(k: Clip): Int {
  val t = (k.hook + " " + k.lines.joinToString(" ") { it.text }).lowercase()
  val n = listOf(hot, dark, funny).map { w -> w.sumOf { t.split(it).size - 1 } }
  return if (n.max() == 0) 0 else n.indexOf(n.max()) + 1
}
private fun tone(e: String, d: Double) = "aevalsrc='$e':d=$d:s=48000,aformat=sample_rates=48000:channel_layouts=stereo"
private const val KICK = "0.5*sin(2*PI*55*t)*exp(-16*mod(t,0.46875))"
private val sfxTone = listOf("0.35*(random(0)-0.5)*sin(PI*t/0.5)" to 0.5, "0.5*sin(2*PI*(400+1200*t)*t)*exp(-25*t)" to 0.15, "0.8*sin(2*PI*60*t)*exp(-5*t)" to 0.8,
  "0.4*sin(2*PI*1320*t)*exp(-6*t)" to 0.6,
  "0.4*sin(2*PI*(200*t+500*t*t))*t" to 0.8,
  "0.35*sin(2*PI*(1800*t-2500*t*t))*exp(-6*t)" to 0.3,
  "0.3*sin(2*PI*if(lt(t,0.08),988,1319)*t)*exp(-6*t)" to 0.4,
  "0.6*(random(0)-0.5)*exp(-25*t)+0.6*sin(2*PI*90*t)*exp(-15*t)" to 0.3,
  "0.3*(random(0)-0.5)*gt(sin(2*PI*30*t),0)" to 0.25,
  "0.4*sin(2*PI*(300*t+8*sin(2*PI*8*t)))*exp(-4*t)" to 0.5,
  "0.5*(random(0)-0.5)*exp(-200*t)" to 0.05,
  "0.25*(sin(2*PI*880*t)+sin(2*PI*1109*t))*exp(-4*t)" to 0.8)
private val bgmTone = listOf("0.15*(sin(2*PI*220*t)+sin(2*PI*277*t)+sin(2*PI*330*t))*(0.6+0.4*sin(PI*t))",
  "$KICK+0.12*(random(0)-0.5)*exp(-40*mod(t+0.23,0.46875))", "0.25*(sin(2*PI*55*t)+sin(2*PI*82*t))*(0.6+0.4*sin(2*PI*0.5*t))",
  "0.12*(sin(2*PI*196*t)+sin(2*PI*247*t)+sin(2*PI*294*t))*exp(-1.5*mod(t,1.5))+0.4*sin(2*PI*50*t)*exp(-14*mod(t,0.75))",
  "0.6*sin(2*PI*50*t)*exp(-12*mod(t,0.46875))+0.12*sin(2*PI*110*t)*(1-exp(-12*mod(t,0.46875)))",
  "0.08*sgn(sin(2*PI*if(lt(mod(t,1),0.25),523,if(lt(mod(t,1),0.5),659,if(lt(mod(t,1),0.75),784,659)))*t))",
  "0.5*sin(2*PI*45*t)*(exp(-20*mod(t,1))+exp(-20*mod(t+0.75,1)))",
  "0.2*sin(2*PI*if(lt(mod(t,2),0.5),262,if(lt(mod(t,2),1.0),330,if(lt(mod(t,2),1.5),392,330)))*t)*exp(-4*mod(t,0.5))",
  "0.1*(sin(2*PI*130*t)+sin(2*PI*196*t)+sin(2*PI*261*t))*(0.6+0.4*sin(2*PI*0.12*t))",
  "0.18*sin(2*PI*if(lt(mod(t,1.6),0.4),392,if(lt(mod(t,1.6),0.8),494,if(lt(mod(t,1.6),1.2000000000000002),587,494)))*t)*exp(-6*mod(t,0.4))+0.3*sin(2*PI*55*t)*exp(-16*mod(t,0.4))")

/** Second pass over the finished clip. run(arguments, seconds) executes FFmpeg. */
fun effects(x: Fx, k: Clip, hold: Double, total: Double, shift: (Double) -> Double, clip: File, dir: File, run: (List<String>, Double) -> Unit): File {
  val m = mood(k)
  val enc = listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "160k", "-movflags", "+faststart")
  var main = clip
  if (x.sfx > 0 || x.trans > 0 || x.bgm > 0) {
    val own = x.bgm == 5 && File(x.bgmFile).exists()
    val args = mutableListOf("-i", clip.path)
    if (own) args += listOf("-stream_loop", "-1", "-i", x.bgmFile)
    val trans = if (x.trans == 1) listOf(2, 3, 4, 2)[m] else x.trans
    val td = x.transDur.toDouble()
    val end = total - td
    val video = when (trans) {
      2 -> "fade=t=in:d=$td,fade=t=out:st=$end:d=$td"
      3 -> "fade=t=in:d=$td:color=white,fade=t=out:st=$end:d=$td:color=white"
      4 -> "zoompan=z='max(1,1.3-0.3*in_time/$td)':d=1:x='iw/2-iw/zoom/2':y='ih/2-ih/zoom/2':s=${x.w}x${x.h}:fps=30"
      5 -> "gblur=sigma=25:enable='lt(t,$td)+gt(t,$end)'"
      6 -> "rgbashift=rh=24:bh=-24:enable='lt(t,$td)+gt(t,$end)'"
      7 -> "hue=s=0:enable='lt(t,$td)+gt(t,$end)'"
      8 -> "pad=iw*2:ih:iw:0,crop=iw/2:ih:x='(iw/2)*min(1,t/$td)':y=0"
      9 -> "scale=${x.w * 11 / 10}:${x.h * 11 / 10},crop=${x.w}:${x.h}:x='(iw-ow)/2*(1+sin(t*80)*(lt(t,$td)+gt(t,$end)))':y='(ih-oh)/2'"
      10 -> "rotate='if(lt(t,$td),($td-t)*0.6,0)'"
      11 -> "zoompan=z='1+0.3*max(0,in_time-$end)/$td':d=1:x='iw/2-iw/zoom/2':y='ih/2-ih/zoom/2':s=${x.w}x${x.h}:fps=30"
      else -> "null" }
    var graph = "[0:v]fps=30,$video[v]"
    val mix = mutableListOf("[0:a]")
    if (x.bgm > 0 && (x.bgm != 5 || own)) {
      val from = if (own) "[1:a]aresample=48000,aformat=channel_layouts=stereo,atrim=0:$total" else tone(bgmTone[if (x.bgm == 1) listOf(0, 1, 2, 1)[m] else if (x.bgm < 5) x.bgm - 2 else x.bgm - 3], total)
      graph += ";$from,volume=${x.vol}[bg]"; mix += "[bg]"
    }
    if (x.sfx > 0) {
      val (e, d) = sfxTone[if (x.sfx == 1) listOf(0, 2, 2, 1)[m] else x.sfx - 2]
      // at the start, then on up to 3 excited or questioning subtitle lines
      val cues = listOf(0.0) + k.lines.filter { l -> (hot + funny + "?").any { l.text.lowercase().contains(it) } }
        .map { shift(hold + it.s - k.s + x.off) }.filter { it > 2 && it < total - 1 }.take(3)
      cues.forEachIndexed { i, at -> graph += ";${tone(e, d)},atempo=${1 / x.sfxLen},adelay=${(at * 1000).toInt()}:all=1[s$i]"; mix += "[s$i]" }
    }
    graph += ";${mix.joinToString("")}amix=inputs=${mix.size}:duration=first:normalize=0,alimiter=limit=0.95[a]"
    main = File(dir, "fx.mp4")
    run(args + listOf("-filter_complex", graph, "-map", "[v]", "-map", "[a]", "-t", "$total") + enc + main.path, total)
  }
  if (!x.intro && !x.outro) return main
  val still = File(dir, "still.png")
  run(listOf("-ss", "${x.still * (total - .2)}", "-i", clip.path, "-frames:v", "1", still.path), 1.0)
  val args = mutableListOf("-i", main.path)
  var graph = "[0:v]fps=30,setsar=1[vm];[0:a]aresample=48000,aformat=channel_layouts=stereo[am]"
  var n = 0
  fun beat(tag: String) {
    n++; args += listOf("-loop", "1", "-framerate", "30", "-t", "2", "-i", still.path)
    graph += ";[$n:v]zoompan=z='1+0.18*exp(-10*mod(on/30,0.46875))':d=1:x='iw/2-iw/zoom/2':y='ih/2-ih/zoom/2':s=${x.w}x${x.h}:fps=30,setsar=1[v$tag];${tone(KICK, 2.0)}[a$tag]"
  }
  if (x.intro) beat("i")
  if (x.outro) beat("o")
  val order = listOfNotNull("i".takeIf { x.intro }, "m", "o".takeIf { x.outro })
  graph += ";" + order.joinToString("") { "[v$it][a$it]" } + "concat=n=${order.size}:v=1:a=1[v][a]"
  val out = File(dir, "final.mp4")
  run(args + listOf("-filter_complex", graph, "-map", "[v]", "-map", "[a]") + enc + out.path, total + 2 * n)
  return out
}
