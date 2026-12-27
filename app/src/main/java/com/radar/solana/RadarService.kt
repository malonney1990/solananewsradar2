package com.radar.solana

import android.app.*
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.util.concurrent.TimeUnit

data class GemAlert(
    val name: String,
    val symbol: String,
    val ca: String,
    val mcap: Double,
    val liquidity: Double,
    val volume5m: Double,
    val securityInfo: String,
    var entryPrice: Double = 0.0,
    var peakPrice: Double = 0.0,
    var initialBuys5m: Int = 0,
    var isMonitoringExit: Boolean = true,
    var exitAlertSent: Boolean = false
)

class RadarService : Service() {
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
    private val alertados = mutableSetOf<String>()
    private var isRunning = false

    private val urlNews = "https://news.google.com/rss?hl=es-419&gl=US&ceid=US:es-419"
    private val urlDexSearch = "https://api.dexscreener.com/latest/dex/search?q="
    private val urlDexTokens = "https://api.dexscreener.com/latest/dex/tokens/"
    private val urlRugCheck = "https://api.rugcheck.xyz/v1/tokens/"
    private val urlSolanaRpc = "https://api.mainnet-beta.solana.com"
    private val urlDexWeb = "https://dexscreener.com/solana/"
    private val urlJupiter = "https://jup.ag/swap/"

    companion object {
        const val CHANNEL_SERVICE_ID = "radar_service_channel"
        const val CHANNEL_ALERTS_ID = "radar_gems_alerts"
        val detectedGems = mutableListOf<GemAlert>()
        var statusLog = "Radar detenido"
        var onUpdateUI: (() -> Unit)? = null

        fun triggerTestAlert(context: Context) {
            val testGem = GemAlert("Test Viral Coin", "TEST", "So11111111111111111111111111111111111111112", 45000.0, 18500.0, 22400.0, "Creador: 2.1% | Top10: 14.5%", 0.001, 0.0015, 120)
            detectedGems.add(0, testGem)
            onUpdateUI?.invoke()
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val n = NotificationCompat.Builder(context, CHANNEL_ALERTS_ID)
                .setContentTitle("PRUEBA: ${testGem.name} ($${testGem.symbol})")
                .setContentText("MCap: $45,000 | Vol 5m: $22,400")
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_ALL)
                .build()
            manager.notify(9999, n)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); createNotificationChannels() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        if (!isRunning) {
            isRunning = true
            startForeground(1, buildServiceNotification("Iniciando escaneo en Solana..."))
            startDiscoveryLoop()
            startEarlyDumpMonitorLoop()
        }
        return START_STICKY
    }

    private fun startDiscoveryLoop() {
        serviceScope.launch {
            while (isActive && isRunning) {
                try {
                    updateStatus("Leyendo noticias virales...")
                    for (kw in fetchNewsKeywords()) {
                        if (!isRunning) break
                        updateStatus("Buscando: '$kw'")
                        scanDexScreener(kw)
                        delay(1500)
                    }
                    updateStatus("Vigilando mercado...")
                } catch (e: Exception) { updateStatus("Reintentando...") }
                delay(20000)
            }
        }
    }

    private fun startEarlyDumpMonitorLoop() {
        serviceScope.launch {
            while (isActive && isRunning) {
                try { monitorActiveGemsForEarlyDump() } catch (e: Exception) { }
                delay(8000)
            }
        }
    }
    private fun monitorActiveGemsForEarlyDump() {
        val activeTokens = detectedGems.filter { it.isMonitoringExit && !it.exitAlertSent }
        if (activeTokens.isEmpty()) return
        val addresses = activeTokens.take(30).joinToString(",") { it.ca }
        val req = Request.Builder().url(urlDexTokens + addresses).build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string() ?: return
            val pairs = JSONObject(body).optJSONArray("pairs") ?: return
            for (i in 0 until pairs.length()) {
                val p = pairs.getJSONObject(i)
                if (p.optString("chainId") != "solana") continue
                val ca = p.getJSONObject("baseToken").getString("address")
                val gem = activeTokens.find { it.ca == ca } ?: continue
                val currentPrice = p.optString("priceUsd", "0").toDoubleOrNull() ?: 0.0
                if (currentPrice <= 0.0) continue
                if (gem.entryPrice == 0.0) gem.entryPrice = currentPrice
                if (currentPrice > gem.peakPrice) gem.peakPrice = currentPrice
                val dropPct = ((gem.peakPrice - currentPrice) / gem.peakPrice) * 100.0
                val txnsM5 = p.optJSONObject("txns")?.optJSONObject("m5")
                val buys5m = txnsM5?.optInt("buys", 0) ?: 0
                val sells5m = txnsM5?.optInt("sells", 0) ?: 0
                val vol5m = p.optJSONObject("volume")?.optDouble("m5", 0.0) ?: 0.0
                var alerta: String? = null
                if (sells5m >= 12 && sells5m > (buys5m * 1.4)) alerta = "DISTRIBUCION: $sells5m ventas vs $buys5m compras."
                else if (gem.initialBuys5m > 20 && buys5m < (gem.initialBuys5m * 0.4) && sells5m >= buys5m) alerta = "AGOTAMIENTO DE COMPRAS: Domina venta."
                else if (dropPct >= 12.0) alerta = "QUIEBRE DE SOPORTE: Cayo ${String.format("%.1f", dropPct)}%."
                else if (vol5m < (gem.volume5m * 0.45)) alerta = "FUGA DE VOLUMEN: Cayo a $${vol5m.toInt()}."
                if (alerta != null) {
                    gem.exitAlertSent = true; gem.isMonitoringExit = false; onUpdateUI?.invoke()
                    sendSellNotification(gem, alerta, currentPrice)
                }
            }
        }
    }

    private fun fetchNewsKeywords(): List<String> {
        val keywords = mutableSetOf<String>()
        val stop = setOf("para", "como", "pero", "sobre", "tras", "este", "esta", "todo", "años", "dice", "nuevo", "nueva", "mundo", "contra", "entre")
        val req = Request.Builder().url(urlNews).build()
        client.newCall(req).execute().use { resp ->
            val xml = resp.body?.string() ?: return emptyList()
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(StringReader(xml))
            var ev = parser.eventType; var inItem = false; var count = 0
            while (ev != XmlPullParser.END_DOCUMENT && count < 10) {
                if (ev == XmlPullParser.START_TAG) {
                    if (parser.name == "item") inItem = true
                    else if (inItem && parser.name == "title") {
                        parser.nextText().split(" - ")[0].split(" ").forEach { w ->
                            val clean = w.filter { it.isLetterOrDigit() }
                            if (clean.length >= 4 && !stop.contains(clean.lowercase())) keywords.add(clean)
                        }
                        count++
                    }
                } else if (ev == XmlPullParser.END_TAG && parser.name == "item") inItem = false
                ev = parser.next()
            }
        }
        return keywords.take(12)
    }

    private fun scanDexScreener(keyword: String) {
        val req = Request.Builder().url(urlDexSearch + keyword).build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string() ?: return
            val pairs = JSONObject(body).optJSONArray("pairs") ?: return
            var bestPair: JSONObject? = null; var maxVol = 0.0
            for (i in 0 until pairs.length()) {
                val p = pairs.getJSONObject(i)
                if (p.optString("chainId") != "solana") continue
                val vol = p.optJSONObject("volume")?.optDouble("m5", 0.0) ?: 0.0
                val liq = p.optJSONObject("liquidity")?.optDouble("usd", 0.0) ?: 0.0
                val tx = p.optJSONObject("txns")?.optJSONObject("m5")
                val buys = tx?.optInt("buys", 0) ?: 0; val sells = tx?.optInt("sells", 0) ?: 0
                if (vol >= 15000.0 && liq >= 10000.0 && buys > (sells * 1.3) && vol > maxVol) {
                    maxVol = vol; bestPair = p
                }
            }
            if (bestPair != null) {
                val base = bestPair.getJSONObject("baseToken")
                val ca = base.getString("address")
                if (alertados.contains(ca)) return
                val (safe, sec) = auditRugCheck(ca)
                if (!safe || hasIdenticalBuys(ca)) { alertados.add(ca); return }
                alertados.add(ca)
                val price = bestPair.optString("priceUsd", "0").toDoubleOrNull() ?: 0.0
                val buys = bestPair.optJSONObject("txns")?.optJSONObject("m5")?.optInt("buys", 0) ?: 0
                val gem = GemAlert(base.getString("name"), base.getString("symbol"), ca, bestPair.optDouble("fdv", 0.0), bestPair.getJSONObject("liquidity").optDouble("usd", 0.0), maxVol, sec, price, price, buys)
                detectedGems.add(0, gem); onUpdateUI?.invoke(); sendGemNotification(gem, keyword)
            }
        }
    }
    private fun auditRugCheck(ca: String): Pair<Boolean, String> {
        val req = Request.Builder().url("$urlRugCheck$ca/report").build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return Pair(false, "Sin reporte")
                val data = JSONObject(resp.body?.string() ?: "{}")
                val meta = data.optJSONObject("token")
                if (meta != null && (!meta.isNull("mintAuthority") || !meta.isNull("freezeAuthority"))) return Pair(false, "Mint/Freeze activo")
                val creatorPct = data.optDouble("creatorBalance", 0.0)
                if (creatorPct > 5.0) return Pair(false, "Creador > 5%")
                val top = data.optJSONArray("topHolders") ?: JSONArray()
                var top10 = 0.0
                for (i in 0 until minOf(10, top.length())) {
                    val h = top.getJSONObject(i)
                    if (h.optString("owner", "").contains("5Q544fKrFoe6tsEbD7S8EmxGTJYAKtTVhAW5Q5pge4j1")) continue
                    if (h.optBoolean("insider", false)) return Pair(false, "Insider")
                    top10 += h.optDouble("pct", 0.0)
                }
                if (top10 > 20.0) return Pair(false, "Top10 > 20%")
                Pair(true, "Creador: ${String.format("%.1f", creatorPct)}% | Top10: ${String.format("%.1f", top10)}%")
            }
        } catch (e: Exception) { Pair(false, "Error") }
    }

    private fun hasIdenticalBuys(ca: String): Boolean {
        val mt = "application/json; charset=utf-8".toMediaType()
        val p1 = """{"jsonrpc":"2.0","id":1,"method":"getSignaturesForAddress","params":["$ca",{"limit":15}]}"""
        return try {
            val r1 = client.newCall(Request.Builder().url(urlSolanaRpc).post(p1.toRequestBody(mt)).build()).execute().use { it.body?.string() } ?: return false
            val res = JSONObject(r1).optJSONArray("result") ?: return false
            if (res.length() < 5) return false
            val amounts = mutableMapOf<Long, Int>()
            for (i in 0 until minOf(10, res.length())) {
                val tx = res.getJSONObject(i)
                if (!tx.isNull("err")) continue
                val p2 = """{"jsonrpc":"2.0","id":1,"method":"getTransaction","params":["${tx.getString("signature")}",{"encoding":"jsonParsed","maxSupportedTransactionVersion":0}]}"""
                val r2 = client.newCall(Request.Builder().url(urlSolanaRpc).post(p2.toRequestBody(mt)).build()).execute().use { it.body?.string() } ?: continue
                val bals = JSONObject(r2).optJSONObject("result")?.optJSONObject("meta")?.optJSONArray("postTokenBalances") ?: continue
                for (j in 0 until bals.length()) {
                    val b = bals.getJSONObject(j)
                    if (b.optString("mint") == ca) {
                        val amt = b.optJSONObject("uiTokenAmount")?.optDouble("uiAmount", 0.0)?.toLong() ?: 0L
                        if (amt > 0L) {
                            val c = (amounts[amt] ?: 0) + 1
                            amounts[amt] = c
                            if (c >= 3) return true
                        }
                    }
                }
            }
            false
        } catch (e: Exception) { false }
    }

    private fun updateStatus(msg: String) {
        statusLog = msg; onUpdateUI?.invoke()
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(1, buildServiceNotification(msg))
    }

    private fun buildServiceNotification(text: String): Notification = NotificationCompat.Builder(this, CHANNEL_SERVICE_ID)
        .setContentTitle("Solana News Radar Activo").setContentText(text).setSmallIcon(android.R.drawable.ic_menu_compass).setOngoing(true).build()

    private fun sendGemNotification(gem: GemAlert, kw: String) {
        val pDex = PendingIntent.getActivity(this, gem.ca.hashCode(), Intent(Intent.ACTION_VIEW, Uri.parse(urlDexWeb + gem.ca)), PendingIntent.FLAG_IMMUTABLE)
        val pJup = PendingIntent.getActivity(this, gem.ca.hashCode() + 1, Intent(Intent.ACTION_VIEW, Uri.parse("${urlJupiter}SOL-${gem.ca}")), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CHANNEL_ALERTS_ID).setContentTitle("ENTRADA: ${gem.name} ($${gem.symbol}) [$kw]")
            .setContentText("MCap: $${gem.mcap.toInt()} | Vol 5m: $${gem.volume5m.toInt()}").setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL).setAutoCancel(true).setContentIntent(pDex)
            .addAction(android.R.drawable.ic_menu_view, "Grafico", pDex).addAction(android.R.drawable.ic_menu_send, "Comprar", pJup).build()
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(System.currentTimeMillis().toInt(), n)
    }

    private fun sendSellNotification(gem: GemAlert, reason: String, price: Double) {
        val pSell = PendingIntent.getActivity(this, gem.ca.hashCode() + 2, Intent(Intent.ACTION_VIEW, Uri.parse("${urlJupiter}${gem.ca}-SOL")), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CHANNEL_ALERTS_ID).setContentTitle("VENDER YA: $${gem.symbol}").setContentText(reason)
            .setSmallIcon(android.R.drawable.ic_dialog_alert).setPriority(NotificationCompat.PRIORITY_MAX).setDefaults(Notification.DEFAULT_ALL)
            .setAutoCancel(true).setContentIntent(pSell).addAction(android.R.drawable.ic_menu_send, "VENDER EN JUPITER", pSell).build()
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(System.currentTimeMillis().toInt(), n)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val m = getSystemService(NotificationManager::class.java)
            m.createNotificationChannel(NotificationChannel(CHANNEL_SERVICE_ID, "Servicio", NotificationManager.IMPORTANCE_LOW))
            m.createNotificationChannel(NotificationChannel(CHANNEL_ALERTS_ID, "Alertas", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) })
        }
    }

    override fun onDestroy() { isRunning = false; statusLog = "Radar detenido"; onUpdateUI?.invoke(); serviceScope.cancel(); super.onDestroy() }
}
