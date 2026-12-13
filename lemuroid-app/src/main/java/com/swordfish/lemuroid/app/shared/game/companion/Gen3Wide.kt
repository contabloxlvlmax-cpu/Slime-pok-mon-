package com.swordfish.lemuroid.app.shared.game.companion

import com.swordfish.lemuroid.app.shared.game.engine.SlimeEngine

/**
 * Slime droid — "Tela cheia" de verdade (mapa expandido) para FireRed/LeafGreen/Emerald.
 *
 * O GBA só desenha 240x160. Aqui a gente desenha o que existiria à esquerda e à direita:
 * lê o mapa carregado (VMap), os metatiles da ROM, os tiles e as paletas da VRAM e o scroll das camadas,
 * e monta as faixas laterais com o mesmo visual do jogo (inclusive NPCs que ainda estão carregados).
 * Antes de desenhar, confere com o tilemap real do jogo se o alinhamento bate; se não bater
 * (batalha, menu de tela cheia, transição), não desenha nada.
 */
object Gen3Wide {
    class Layout(
        val frlg: Boolean,
        val vmap: Long,
        val mapHeader: Long,
        val saveBlock1Ptr: Long,
        val camera: Long,
        val objectEvents: Long,
        val sprites: Long,
        val coordOffsetX: Long,
        val coordOffsetY: Long,
    )

    private val FRLG =
        Layout(true, 0x03005040, 0x02036DFC, 0x03005008, 0x03000E90, 0x02036E38, 0x0202063C, 0x02021BC8, 0x02021BCA)
    private val EMERALD =
        Layout(false, 0x03005DC0, 0x02037318, 0x03005D8C, 0x03000E20, 0x02037350, 0x02020630, 0x02021BBC, 0x02021BBE)

    /** Precisa do motor Slime v2 (lê o scroll dos BGs). */
    fun supported(): Layout? {
        if (SlimeEngine.version() < 2) return null
        val code = SlimeEngine.read(0x080000AC, 4)?.let { String(it, Charsets.US_ASCII) } ?: return null
        return when {
            code.startsWith("BPR") || code.startsWith("BPG") -> FRLG
            code.startsWith("BPE") -> EMERALD
            else -> null
        }
    }
}

class Gen3WideRenderer(private val lay: Gen3Wide.Layout, val extra: Int) {
    val width = 240 + 2 * extra
    val height = 160
    val pixels = IntArray(width * height)

    private val numPrimary = if (lay.frlg) 640 else 512
    private val numTotal = 1024

    // Metatiles do tileset atual (cache por par de tilesets)
    private var tsKey = 0L
    private val metatiles = IntArray(numTotal * 8)
    private val layerType = IntArray(numTotal)

    // Memória lida a cada quadro
    private var io = ByteArray(0)
    private var vram = ByteArray(0)
    private var pal = IntArray(512)

    private fun ByteArray.u8(o: Int) = this[o].toInt() and 0xFF

    private fun ByteArray.u16(o: Int) = u8(o) or (u8(o + 1) shl 8)

    private fun ByteArray.s16(o: Int) = u16(o).toShort().toInt()

    private fun ByteArray.u32(o: Int) = (u16(o).toLong() or (u16(o + 2).toLong() shl 16))

    private fun rd(
        addr: Long,
        len: Int,
    ) = SlimeEngine.read(addr, len)

    private fun loadTilesets(
        primary: Long,
        secondary: Long,
    ): Boolean {
        val key = (primary shl 32) xor secondary
        if (key == tsKey) return true
        val attrOff = if (lay.frlg) 0x14 else 0x10
        val attrSize = if (lay.frlg) 4 else 2
        fun loadOne(
            ts: Long,
            first: Int,
            count: Int,
        ): Boolean {
            if (ts !in 0x08000000L..0x09FFFFFFL) return false
            val head = rd(ts, 0x18) ?: return false
            val mt = head.u32(0x0C)
            val at = head.u32(attrOff)
            if (mt !in 0x08000000L..0x09FFFFFFL || at !in 0x08000000L..0x09FFFFFFL) return false
            val mtBytes = rd(mt, count * 16) ?: return false
            val atBytes = rd(at, count * attrSize) ?: return false
            for (i in 0 until count) {
                for (k in 0 until 8) metatiles[(first + i) * 8 + k] = mtBytes.u16(i * 16 + k * 2)
                layerType[first + i] =
                    if (lay.frlg) {
                        ((atBytes.u32(i * 4) and 0x60000000L) shr 29).toInt()
                    } else {
                        (atBytes.u16(i * 2) and 0xF000) shr 12
                    }
            }
            return true
        }
        if (!loadOne(primary, 0, numPrimary)) return false
        if (!loadOne(secondary, numPrimary, numTotal - numPrimary)) return false
        tsKey = key
        return true
    }

    /** Entradas de tilemap que o jogo põe em BG1/BG2/BG3 para um metatile (4 cada). */
    private fun layerEntries(
        id: Int,
        bg: Int,
        out: IntArray,
    ): Boolean {
        val m = id.coerceIn(0, numTotal - 1)
        val base = m * 8
        when (layerType[m]) {
            2 -> // SPLIT: baixo→BG3, nada no BG2, cima→BG1
                when (bg) {
                    3 -> for (k in 0..3) out[k] = metatiles[base + k]
                    2 -> return false
                    else -> for (k in 0..3) out[k] = metatiles[base + 4 + k]
                }
            1 -> // COVERED: baixo→BG3, cima→BG2
                when (bg) {
                    3 -> for (k in 0..3) out[k] = metatiles[base + k]
                    2 -> for (k in 0..3) out[k] = metatiles[base + 4 + k]
                    else -> return false
                }
            else -> // NORMAL: BG3 vazio (0x3014), baixo→BG2, cima→BG1
                when (bg) {
                    3 -> for (k in 0..3) out[k] = 0x3014
                    2 -> for (k in 0..3) out[k] = metatiles[base + k]
                    else -> for (k in 0..3) out[k] = metatiles[base + 4 + k]
                }
        }
        return true
    }

    private class MapView(val w: Int, val h: Int, val x0: Int, val y0: Int, val cols: Int, val rows: Int, val ids: IntArray, val border: IntArray, val bw: Int, val bh: Int)

    private fun metatileAt(
        mv: MapView,
        x: Int,
        y: Int,
    ): Int {
        val cx = x - mv.x0
        val cy = y - mv.y0
        var id = 0x3FF
        if (x in 0 until mv.w && y in 0 until mv.h && cx in 0 until mv.cols && cy in 0 until mv.rows) {
            id = mv.ids[cy * mv.cols + cx] and 0x3FF
        }
        if (id != 0x3FF) return id
        // Fora do mapa (ou bloco 0x3FF = indefinido): o jogo desenha os blocos de borda
        if (mv.border.isEmpty()) return 0
        val bx: Int
        val by: Int
        if (lay.frlg) {
            bx = Math.floorMod(x - 7, mv.bw)
            by = Math.floorMod(y - 7, mv.bh)
        } else {
            bx = (x + 1) and 1
            by = (y + 1) and 1
        }
        return mv.border[by * mv.bw + bx] and 0x3FF
    }

    private fun toArgb(c: Int): Int {
        val r = (c and 0x1F)
        val g = (c shr 5) and 0x1F
        val b = (c shr 10) and 0x1F
        return (0xFF shl 24) or ((r shl 3 or (r shr 2)) shl 16) or ((g shl 3 or (g shr 2)) shl 8) or (b shl 3 or (b shr 2))
    }

    /** true = desenhou as faixas; false = fora do mapa normal (as faixas ficam pretas). */
    fun render(): Boolean {
        val ok = runCatching { renderInternal() }.getOrDefault(false)
        if (!ok) clearSides()
        return ok
    }

    private fun clearSides() {
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until extra) pixels[row + x] = 0xFF000000.toInt()
            for (x in extra + 240 until width) pixels[row + x] = 0xFF000000.toInt()
        }
    }

    private fun renderInternal(): Boolean {
        io = rd(0x04000000, 0x60) ?: return false
        val dispcnt = io.u16(0)
        if (dispcnt and 0x7 != 0 || dispcnt and 0x80 != 0) return false // precisa modo 0 e tela ligada
        if (dispcnt and (1 shl 10) == 0) return false // BG2 (camada do meio do mapa) ligada

        val sb1 = rd(lay.saveBlock1Ptr, 4)?.u32(0) ?: return false
        val posB = rd(sb1, 4) ?: return false
        val posX = posB.s16(0)
        val posY = posB.s16(2)

        val vm = rd(lay.vmap, 12) ?: return false
        val mapW = vm.u32(0).toInt()
        val mapH = vm.u32(4).toInt()
        val mapPtr = vm.u32(8)
        if (mapW !in 1..1024 || mapH !in 1..1024 || mapPtr !in 0x02000000L..0x0203FFFFL) return false

        val layoutPtr = rd(lay.mapHeader, 4)?.u32(0) ?: return false
        if (layoutPtr !in 0x08000000L..0x09FFFFFFL) return false
        val ml = rd(layoutPtr, 0x1C) ?: return false
        if (!loadTilesets(ml.u32(0x10), ml.u32(0x14))) return false
        val bw = if (lay.frlg) ml.u8(0x18).coerceAtLeast(1) else 2
        val bh = if (lay.frlg) ml.u8(0x19).coerceAtLeast(1) else 2
        val borderPtr = ml.u32(0x08)
        val border =
            if (borderPtr in 0x08000000L..0x09FFFFFFL && bw * bh <= 64) {
                rd(borderPtr, bw * bh * 2)?.let { b -> IntArray(bw * bh) { b.u16(it * 2) } } ?: IntArray(0)
            } else {
                IntArray(0)
            }

        // Pedaço do mapa necessário: a tela + as laterais + folga
        val marginM = extra / 16 + 3
        val x0 = posX - marginM
        val y0 = posY - 2
        val cols = 15 + marginM * 2 + 1
        val rows = 10 + 5
        val ids = IntArray(cols * rows)
        for (r in 0 until rows) {
            val my = y0 + r
            if (my !in 0 until mapH) continue
            val cx0 = x0.coerceAtLeast(0)
            val cx1 = (x0 + cols).coerceAtMost(mapW)
            if (cx1 <= cx0) continue
            val b = rd(mapPtr + (my.toLong() * mapW + cx0) * 2, (cx1 - cx0) * 2) ?: return false
            for (i in 0 until cx1 - cx0) ids[r * cols + (cx0 - x0) + i] = b.u16(i * 2)
        }
        val mv = MapView(mapW, mapH, x0, y0, cols, rows, ids, border, bw, bh)

        vram = rd(0x06000000, 0x18000) ?: return false
        val palB = rd(0x05000000, 0x400) ?: return false
        for (i in 0 until 512) pal[i] = toArgb(palB.u16(i * 2))

        // Alinhamento: onde no tilemap (anel 32x32) o jogo pôs o metatile (posX, posY)?
        val cnt2 = io.u16(0x0C)
        val screen2 = ((cnt2 shr 8) and 0x1F) * 0x800
        val cam = rd(lay.camera, 4)
        val guessTx = cam?.u8(2) ?: 0
        val guessTy = cam?.u8(3) ?: 0
        val tmp = IntArray(4)
        fun score(
            tx: Int,
            ty: Int,
        ): Int {
            var hit = 0
            var i = 0
            while (i < 15) {
                var j = 0
                while (j < 10) {
                    val id = metatileAt(mv, posX + i, posY + j)
                    val exp = if (layerEntries(id, 2, tmp)) tmp[0] else 0
                    val tX = (tx + 2 * i) and 31
                    val tY = (ty + 2 * j) and 31
                    if (vram.u16(screen2 + (tY * 32 + tX) * 2) == exp) hit++
                    j += 3
                }
                i += 2
            }
            return hit // de 32
        }
        var bestTx = guessTx and 31
        var bestTy = guessTy and 31
        var best = score(bestTx, bestTy)
        if (best < 26) {
            for (ty in 0 until 32 step 2) for (tx in 0 until 32 step 2) {
                val s = score(tx, ty)
                if (s > best) {
                    best = s
                    bestTx = tx
                    bestTy = ty
                }
            }
        }
        if (best < 24) return false

        val hofs = io.u16(0x18) and 0x1FF
        val vofs = io.u16(0x1A) and 0x1FF
        val dx = wrap(bestTx * 8 - hofs)
        val dy = wrap(bestTy * 8 - vofs)

        // Fundo
        val backdrop = pal[0]
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until extra) pixels[row + x] = backdrop
            for (x in extra + 240 until width) pixels[row + x] = backdrop
            for (x in extra until extra + 240) pixels[row + x] = 0 // centro transparente: o jogo aparece por baixo
        }

        // Ordem de desenho por prioridade (3 = mais ao fundo)
        val prio = IntArray(4) { io.u16(0x08 + it * 2) and 3 }
        val sprites = readSprites()
        for (p in 3 downTo 0) {
            for (bg in 3 downTo 1) {
                if (prio[bg] != p || dispcnt and (1 shl (8 + bg)) == 0) continue
                drawBg(mv, bg, posX, posY, dx, dy)
            }
            if (dispcnt and (1 shl 12) != 0) drawSprites(sprites, p)
        }
        return true
    }

    private fun wrap(v: Int): Int {
        var r = Math.floorMod(v, 256)
        if (r >= 128) r -= 256
        return r
    }

    private fun inSide(x: Int) = x < extra || x >= extra + 240

    private fun drawBg(
        mv: MapView,
        bg: Int,
        posX: Int,
        posY: Int,
        dx: Int,
        dy: Int,
    ) {
        val charBase = ((io.u16(0x08 + bg * 2) shr 2) and 3) * 0x4000
        val tmp = IntArray(4)
        val mLeft = Math.floorDiv(-extra - dx, 16) - 1
        val mRight = Math.floorDiv(240 + extra - dx, 16) + 1
        val mTop = Math.floorDiv(-dy, 16) - 1
        val mBottom = Math.floorDiv(160 - dy, 16) + 1
        for (mj in mTop..mBottom) {
            for (mi in mLeft..mRight) {
                val ox = dx + mi * 16 + extra
                val oy = dy + mj * 16
                // Metatiles inteiramente dentro do centro já foram desenhados pelo GBA
                if (ox >= extra && ox + 16 <= extra + 240) continue
                val id = metatileAt(mv, posX + mi, posY + mj)
                if (!layerEntries(id, bg, tmp)) continue
                for (k in 0..3) drawTile(tmp[k], charBase, ox + (k and 1) * 8, oy + (k shr 1) * 8)
            }
        }
    }

    private fun drawTile(
        e: Int,
        charBase: Int,
        ox: Int,
        oy: Int,
    ) {
        val tile = e and 0x3FF
        val hf = e and 0x400 != 0
        val vf = e and 0x800 != 0
        val palBase = ((e shr 12) and 0xF) * 16
        val tileAddr = charBase + tile * 32
        if (tileAddr + 32 > 0x10000) return
        for (py in 0..7) {
            val y = oy + py
            if (y !in 0 until height) continue
            val sy = if (vf) 7 - py else py
            for (px in 0..7) {
                val x = ox + px
                if (x !in 0 until width || !inSide(x)) continue
                val sx = if (hf) 7 - px else px
                val b = vram.u8(tileAddr + sy * 4 + (sx shr 1))
                val ci = if (sx and 1 == 0) b and 0xF else b shr 4
                if (ci != 0) pixels[y * width + x] = pal[palBase + ci]
            }
        }
    }

    private class Spr(val x: Int, val y: Int, val w: Int, val h: Int, val tile: Int, val pal: Int, val prio: Int, val hf: Boolean, val vf: Boolean, val bpp8: Boolean)

    private val sizes =
        arrayOf(
            arrayOf(intArrayOf(8, 8), intArrayOf(16, 16), intArrayOf(32, 32), intArrayOf(64, 64)),
            arrayOf(intArrayOf(16, 8), intArrayOf(32, 8), intArrayOf(32, 16), intArrayOf(64, 32)),
            arrayOf(intArrayOf(8, 16), intArrayOf(8, 32), intArrayOf(16, 32), intArrayOf(32, 64)),
        )

    /** NPCs carregados (os que o jogo esconde por estarem fora dos 240 pixels). */
    private fun readSprites(): List<Spr> {
        val ev = rd(lay.objectEvents, 16 * 0x24) ?: return emptyList()
        val all = rd(lay.sprites, 64 * 0x44) ?: return emptyList()
        val co = rd(lay.coordOffsetX, 4) ?: return emptyList()
        val cox = co.s16(0)
        val coy = co.s16(2)
        val out = ArrayList<Spr>()
        for (i in 0 until 16) {
            val o = i * 0x24
            if (ev.u8(o) and 1 == 0) continue // inativo
            if (ev.u8(o + 1) and 0x20 != 0) continue // invisível de propósito
            val id = ev.u8(o + 4)
            if (id >= 64) continue
            val s = id * 0x44
            val flags = all.u8(s + 0x3E)
            if (flags and 1 == 0) continue
            val a0 = all.u16(s)
            val a1 = all.u16(s + 2)
            val a2 = all.u16(s + 4)
            val shape = (a0 shr 14) and 3
            if (shape == 3 || (a0 shr 8) and 3 != 0) continue // sem rotação
            val size = (a1 shr 14) and 3
            val wh = sizes[shape][size]
            val useOff = flags and 2 != 0
            val x = all.s16(s + 0x20) + all.s16(s + 0x24) + all[s + 0x28].toInt() + (if (useOff) cox else 0)
            val y = all.s16(s + 0x22) + all.s16(s + 0x26) + all[s + 0x29].toInt() + (if (useOff) coy else 0)
            out +=
                Spr(
                    x, y, wh[0], wh[1], a2 and 0x3FF, (a2 shr 12) and 0xF, (a2 shr 10) and 3,
                    a1 and 0x1000 != 0, a1 and 0x2000 != 0, a0 and 0x2000 != 0,
                )
        }
        return out.sortedBy { it.y + it.h }
    }

    private fun drawSprites(
        list: List<Spr>,
        p: Int,
    ) {
        for (s in list) {
            if (s.prio != p) continue
            val ox = s.x + extra
            if (ox + s.w <= 0 || ox >= width || s.y + s.h <= 0 || s.y >= height) continue
            if (ox >= extra && ox + s.w <= extra + 240) continue // o GBA já desenhou
            val tilesPerRow = s.w / 8
            for (py in 0 until s.h) {
                val y = s.y + py
                if (y !in 0 until height) continue
                val sy = if (s.vf) s.h - 1 - py else py
                for (px in 0 until s.w) {
                    val x = ox + px
                    if (x !in 0 until width || !inSide(x)) continue
                    val sx = if (s.hf) s.w - 1 - px else px
                    val ci: Int
                    val color: Int
                    if (s.bpp8) {
                        val t = s.tile + ((sy shr 3) * tilesPerRow + (sx shr 3)) * 2
                        val addr = 0x10000 + t * 32 + (sy and 7) * 8 + (sx and 7)
                        if (addr >= 0x18000) continue
                        ci = vram.u8(addr)
                        color = pal[256 + ci]
                    } else {
                        val t = s.tile + (sy shr 3) * tilesPerRow + (sx shr 3)
                        val addr = 0x10000 + t * 32 + (sy and 7) * 4 + ((sx and 7) shr 1)
                        if (addr >= 0x18000) continue
                        val b = vram.u8(addr)
                        ci = if (sx and 1 == 0) b and 0xF else b shr 4
                        color = pal[256 + s.pal * 16 + ci]
                    }
                    if (ci != 0) pixels[y * width + x] = color
                }
            }
        }
    }
}
