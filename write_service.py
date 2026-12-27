import base64

def dec(s):
    return base64.b64decode(s).decode()

u_news = dec("aHR0cHM6Ly9uZXdzLmdvb2dsZS5jb20vcnNzP2hsPWVzLTQxOSZnbD1VUyZjZWlkPVVTOmVzLTQxOQ==")
u_dsearch = dec("aHR0cHM6Ly9hcGkuZGV4c2NyZWVuZXIuY29tL2xhdGVzdC9kZXgvc2VhcmNoP3E9")
u_dtokens = dec("aHR0cHM6Ly9hcGkuZGV4c2NyZWVuZXIuY29tL2xhdGVzdC9kZXgvdG9rZW5zLw==")
u_rug = dec("aHR0cHM6Ly9hcGkucnVnY2hlY2sueHl6L3YxL3Rva2Vucy8=")
u_rpc = dec("aHR0cHM6Ly9hcGkubWFpbm5ldC1iZXRhLnNvbGFuYS5jb20=")
u_dweb = dec("aHR0cHM6Ly9kZXhzY3JlZW5lci5jb20vc29sYW5hLw==")
u_jup = dec("aHR0cHM6Ly9qdXAuYWcvc3dhcC8=")

service_kt = f"""package com.radar.solana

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

class RadarService : Service() {{

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val alertados = mutableSetOf<String>()
    private var isRunning = false

    private val urlNews = "{u_news}"
    private val urlDexSearch = "{u_dsearch}"
    private val urlDexTokens = "{u_dtokens}"
    private val urlRugCheck = "{u_rug}"
    private val urlSolanaRpc = "{u_rpc}"
    private val urlDexWeb = "{u_dweb}"
    private val urlJupiter = "{u_jup}"

    companion object {{
        const val CHANNEL_SERVICE_ID = "radar_service_channel"
        const val CHANNEL_ALERTS_ID = "radar_gems_alerts"
        val detectedGems = mutableListOf<GemAlert>()
        var statusLog = "Radar detenido"
        var onUpdateUI: (() -> Unit)? = null

        fun triggerTestAlert(context: Context) {{
            val testGem = GemAlert(
                name = "Test Viral Coin",
                symbol = "TEST",
                ca = "So11111111111111111111111111111111111111112",
                mcap = 45000.0,
                liquidity = 18500.0,
                volume5m = 22400.0,
                securityInfo = "Creador: 2.1% | Top10: 14.5%",
                entryPrice = 0.001,
                peakPrice = 0.0015,
                initialBuys5m = 120
            )
            detectedGems.add(0, testGem)
            onUpdateUI?.invoke()

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS_ID)
                .setContentTitle("PRUEBA: ${{testGem.name}} ($${{testGem.symbol}})")
                .setContentText("MCap: $45,000 | Vol 5m: $22,400 | ${{testGem.securityInfo}}")
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_ALL)
                .build()

            manager.notify(9999, notification)
        }}
    }}

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {{
        super.onCreate()
        createNotificationChannels()
    }}

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {{
        if (intent?.action == "STOP") {{
            stopSelf()
            return START_NOT_STICKY
        }}

        if (!isRunning) {{
            isRunning = true
            startForeground(1, buildServiceNotification("Iniciando escaneo en Solana..."))
            startDiscoveryLoop()
            startEarlyDumpMonitorLoop()
        }}
        return START_STICKY
    }}

    private fun startDiscoveryLoop() {{
        serviceScope.launch {{
            while (isActive && isRunning) {{
                try {{
                    updateStatus("Leyendo noticias virales...")
                    val keywords = fetchNewsKeywords()
                    for (kw in keywords) {{
                        if (!isRunning) break
                        updateStatus("Buscando tendencia: '$kw'")
                        scanDexScreener(kw)
                        delay(1500)
                    }}
                    updateStatus("Vigilando mercado... (Ciclo completo)")
                }} catch (e: Exception) {{
                    updateStatus("Reintentando conexion...")
                }}
                delay(20000)
            }}
        }}
    }}

    private fun startEarlyDumpMonitorLoop() {{
        serviceScope.launch {{
            while (isActive && isRunning) {{
                try {{
                    monitorActiveGemsForEarlyDump()
                }} catch (e: Exception) {{ }}
                delay(8000)
            }}
        }}
    }}

    private fun monitorActiveGemsForEarlyDump() {{
        val activeTokens = detectedGems.filter {{ it.isMonitoringExit && !it.exitAlertSent }}
        if (activeTokens.isEmpty()) return

        val addresses = activeTokens.take(30).joinToString(",") {{ it.ca }}
        val req = Request.Builder().url(urlDexTokens + addresses).build()

        client.newCall(req).execute().use {{ resp ->
            val body = resp.body?.string() ?: return
            val pairs = JSONObject(body).optJSONArray("pairs") ?: return

            for (i in 0 until pairs.length()) {{
                val p = pairs.getJSONObject(i)
                if (p.optString("chainId") != "solana") continue

                val ca = p.getJSONObject("baseToken").getString("address")
                val gem = activeTokens.find {{ it.ca == ca }} ?: continue

                val currentPrice = p.optString("priceUsd", "0").toDoubleOrNull() ?: 0.0
                if (currentPrice <= 0.0) continue

                if (gem.entryPrice == 0.0) gem.entryPrice = currentPrice
                if (currentPrice > gem.peakPrice) gem.peakPrice = currentPrice

                val dropFromPeakPct = ((gem.peakPrice - currentPrice) / gem.peakPrice) * 100.0
                val txnsM5 = p.optJSONObject("txns")?.optJSONObject("m5")
                val buys5m = txnsM5?.optInt("buys", 0) ?: 0
                val sells5m = txnsM5?.optInt("sells", 0) ?: 0
                val currentVol5m = p.optJSONObject("volume")?.optDouble("m5", 0.0) ?: 0.0

                var alertaPreventiva: String? = null

                if (sells5m >= 12 && sells5m > (buys5m * 1.4)) {{
                    alertaPreventiva = "DISTRIBUCION: $sells5m ventas vs $buys5m compras (5m). Ballenas saliendo."
                }} else if (gem.initialBuys5m > 20 && buys5m < (gem.initialBuys5m * 0.4) && sells5m >= buys5m) {{
                    alertaPreventiva = "AGOTAMIENTO DE COMPRAS: Cayeron compras ($buys5m) y domina venta."
                }} else if (dropFromPeakPct >= 12.0) {{
                    alertaPreventiva = "QUIEBRE DE SOPORTE: Cayo ${{String.format("%.1f", dropFromPeakPct)}}% desde su pico."
                }} else if (currentVol5m < (gem.volume5m * 0.45)) {{
                    alertaPreventiva = "FUGA DE VOLUMEN: Flujo cayo a $${{currentVol5m.toInt()}} en 5m."
                }}

                if (alertaPreventiva != null) {{
                    gem.exitAlertSent = true
                    gem.isMonitoringExit = false
                    onUpdateUI?.invoke()
                    sendSellNotification(gem, alertaPreventiva, currentPrice)
                }}
            }}
        }}
    }}

    private fun fetchNewsKeywords(): List<String> {{
        val keywords = mutableSetOf<String>()
        val stopWords = setOf("para", "como", "pero", "sobre", "tras", "este", "esta", "todo", "dice", "nuevo", "nueva", "mundo", "contra", "entre")
        val req = Request.Builder().url(urlNews).build()

        client.newCall(req).execute().use {{ resp ->
            val xml = resp.body?.string() ?: return emptyList()
            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))

            var eventType = parser.eventType
            var insideItem = false
            var count = 0

            while (eventType != XmlPullParser.END_DOCUMENT && count < 10) {{
                if (eventType == XmlPullParser.START_TAG) {{
                    if (parser.name == "item") insideItem = true
                    else if (insideItem && parser.name == "title") {{
                        val title = parser.nextText().split(" - ")[0]
                        title.split(" ").forEach {{ word ->
                            val clean = word.filter {{ it.isLetterOrDigit() }}
                            if (clean.length >= 4 && !stopWords.contains(clean.lowercase())) {{
                                keywords.add(clean)
                            }}
                        }}
                        count++
                    }}
                }} else if (eventType == XmlPullParser.END_TAG && parser.name == "item") {{
                    insideItem = false
                }}
                eventType = parser.next()
            }}
        }}
        return keywords.take(12)
    }}

    private fun scanDexScreener(keyword: String) {{
        val req = Request.Builder().url(urlDexSearch + keyword).build()

        client.newCall(req).execute().use {{ resp -> val body = resp.body?.string() ?: return
val json = JSONObject(body)
val pairs = json.optJSONArray("pairs") ?: return
var bestPair: JSONObject? = null
var maxVol5m = 0.0
for (i in 0 until pairs.length()) {{
val p = pairs.getJSONObject(i)
if (p.optString("chainId") != "solana") continue
val vol5m = p.optJSONObject("volume")?.optDouble("m5", 0.0) ?: 0.0
val liq = p.optJSONObject("liquidity")?.optDouble("usd", 0.0) ?: 0.0
val txnsM5 = p.optJSONObject("txns")?.optJSONObject("m5")
val buys = txnsM5?.optInt("buys", 0) ?: 0
val sells = txnsM5?.optInt("sells", 0) ?: 0
if (vol5m >= 15000.0 && liq >= 10000.0 && buys > (sells * 1.3)) {{
if (vol5m > maxVol5m) {{
maxVol5m = vol5m
bestPair = p
}}
}}
}}
if (bestPair != null) {{
val baseToken = bestPair.getJSONObject("baseToken")
val ca = baseToken.getString("address")
if (alertados.contains(ca)) return
val (isSafe, secDetail) = auditRugCheck(ca)
if (!isSafe || hasIdenticalBuys(ca)) {{
alertados.add(ca)
return
}}
alertados.add(ca)
val currentPrice = bestPair.optString("priceUsd", "0").toDoubleOrNull() ?: 0.0
val initialBuys = bestPair.optJSONObject("txns")?.optJSONObject("m5")?.optInt("buys", 0) ?: 0
val gem = GemAlert(
name = baseToken.getString("name"),
symbol = baseToken.getString("symbol"),
ca = ca,
mcap = bestPair.optDouble("fdv", 0.0),
liquidity = bestPair.getJSONObject("liquidity").optDouble("usd", 0.0),
volume5m = maxVol5m,
securityInfo = secDetail,
entryPrice = currentPrice,
peakPrice = currentPrice,
initialBuys5m = initialBuys
)
detectedGems.add(0, gem)
onUpdateUI?.invoke()
sendGemNotification(gem, keyword)
}}
}}
}}
private fun auditRugCheck(ca: String): Pair<Boolean, String> {{
val req = Request.Builder().url("$urlRugCheck$ca/report").build()
return try {{
client.newCall(req).execute().use {{ resp ->
if (!resp.isSuccessful) return Pair(false, "Sin reporte")
val data = JSONObject(resp.body?.string() ?: "{{}}")
val tokenMeta = data.optJSONObject("token")
if (tokenMeta != null) {{
if (!tokenMeta.isNull("mintAuthority") || !tokenMeta.isNull("freezeAuthority")) {{
return Pair(false, "Mint/Freeze activo")
}}
}}
val creatorPct = data.optDouble("creatorBalance", 0.0)
if (creatorPct > 5.0) return Pair(false, "Creador > 5%")
val topHolders = data.optJSONArray("topHolders") ?: JSONArray()
var top10Pct = 0.0
for (i in 0 until minOf(10, topHolders.length())) {{
val h = topHolders.getJSONObject(i)
val owner = h.optString("owner", "")
if (owner.contains("5Q544fKrFoe6tsEbD7S8EmxGTJYAKtTVhAW5Q5pge4j1")) continue
if (h.optBoolean("insider", false)) return Pair(false, "Insider detectado")
top10Pct += h.optDouble("pct", 0.0)
}}
if (top10Pct > 20.0) return Pair(false, "Top10 > 20%")
Pair(true, "Creador: ${{String.format("%.1f", creatorPct)}}% | Top10: ${{String.format("%.1f", top10Pct)}}%")
}}
}} catch (e: Exception) {{
Pair(false, "Error RugCheck")
}}
}}
private fun hasIdenticalBuys(ca: String): Boolean {{
val mediaType = "application/json; charset=utf-8".toMediaType()
val sigPayload = "{{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"getSignaturesForAddress\",\"params\":[\"$ca\",{{\"limit\":15}}]}}"
return try {{
val sigReq = Request.Builder().url(urlSolanaRpc).post(sigPayload.toRequestBody(mediaType)).build()
val sigBody = client.newCall(sigReq).execute().use {{ it.body?.string() }} ?: return false
val results = JSONObject(sigBody).optJSONArray("result") ?: return false
if (results.length() < 5) return false
val amounts = mutableMapOf<Long, Int>()
for (i in 0 until minOf(10, results.length())) {{
val txObj = results.getJSONObject(i)
if (!txObj.isNull("err")) continue
val sig = txObj.getString("signature")
val txPayload = "{{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"getTransaction\",\"params\":[\"$sig\",{{\"encoding\":\"jsonParsed\",\"maxSupportedTransactionVersion\":0}}]}}"
val txReq = Request.Builder().url(urlSolanaRpc).post(txPayload.toRequestBody(mediaType)).build()
val txBody = client.newCall(txReq).execute().use {{ it.body?.string() }} ?: continue
val postBalances = JSONObject(txBody).optJSONObject("result")?.optJSONObject("meta")?.optJSONArray("postTokenBalances") ?: continue
for (j in 0 until postBalances.length()) {{
val bal = postBalances.getJSONObject(j)
if (bal.optString("mint") == ca) {{
val uiAmount = bal.optJSONObject("uiTokenAmount")?.optDouble("uiAmount", 0.0) ?: 0.0
if (uiAmount > 0) {{
val wholeAmount = uiAmount.toLong()
val count = (amounts[wholeAmount] ?: 0) + 1
amounts[wholeAmount] = count
if (count >= 3) return true
}}
}}
}}
}}
false
}} catch (e: Exception) {{
false
}}
}}
private fun updateStatus(msg: String) {{
statusLog = msg
onUpdateUI?.invoke()
val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
manager.notify(1, buildServiceNotification(msg))
}}
private fun buildServiceNotification(text: String): Notification {{
return NotificationCompat.Builder(this, CHANNEL_SERVICE_ID)
.setContentTitle("Solana News Radar Activo")
.setContentText(text)
.setSmallIcon(android.R.drawable.ic_menu_compass)
.setOngoing(true)
.build()
}}
private fun sendGemNotification(gem: GemAlert, keyword: String) {{
val dexIntent = Intent(Intent.ACTION_VIEW, Uri.parse(urlDexWeb + gem.ca))
val pendingDex = PendingIntent.getActivity(this, gem.ca.hashCode(), dexIntent, PendingIntent.FLAG_IMMUTABLE)
val jupiterIntent = Intent(Intent.ACTION_VIEW, Uri.parse("${{urlJupiter}}SOL-${{gem.ca}}"))
val pendingJupiter = PendingIntent.getActivity(this, gem.ca.hashCode() + 1, jupiterIntent, PendingIntent.FLAG_IMMUTABLE)
val notification = NotificationCompat.Builder(this, CHANNEL_ALERTS_ID)
.setContentTitle("ENTRADA: ${{gem.name}} ($${{gem.symbol}}) [$keyword]")
.setContentText("MCap: $${{gem.mcap.toInt()}} | Vol 5m: $${{gem.volume5m.toInt()}} | ${{gem.securityInfo}}")
.setSmallIcon(android.R.drawable.ic_dialog_alert)
.setPriority(NotificationCompat.PRIORITY_HIGH)
.setDefaults(Notification.DEFAULT_ALL)
.setAutoCancel(true)
.setContentIntent(pendingDex)
.addAction(android.R.drawable.ic_menu_view, "Ver Grafico", pendingDex)
.addAction(android.R.drawable.ic_menu_send, "Comprar (Jupiter)", pendingJupiter)
.build()
val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
manager.notify(System.currentTimeMillis().toInt(), notification)
}}
private fun sendSellNotification(gem: GemAlert, reason: String, currentPrice: Double) {{
val jupiterSellIntent = Intent(Intent.ACTION_VIEW, Uri.parse("${{urlJupiter}}${{gem.ca}}-SOL"))
val pendingSell = PendingIntent.getActivity(this, gem.ca.hashCode() + 2, jupiterSellIntent, PendingIntent.FLAG_IMMUTABLE)
val notification = NotificationCompat.Builder(this, CHANNEL_ALERTS_ID)
.setContentTitle("VENDER YA: $${{gem.symbol}}")
.setContentText(reason)
.setStyle(NotificationCompat.BigTextStyle().bigText("$reason\nPrecio actual: $${{String.format("%.6f", currentPrice)}}. Vende antes de la sobreventa masiva!"))
.setSmallIcon(android.R.drawable.ic_dialog_alert)
.setPriority(NotificationCompat.PRIORITY_MAX)
.setDefaults(Notification.DEFAULT_ALL)
.setAutoCancel(true)
.setContentIntent(pendingSell)
.addAction(android.R.drawable.ic_menu_send, "VENDER EN JUPITER", pendingSell)
.build()
val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
manager.notify(System.currentTimeMillis().toInt(), notification)
}}
private fun createNotificationChannels() {{
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {{
val serviceChannel = NotificationChannel(CHANNEL_SERVICE_ID, "Servicio de Escaneo", NotificationManager.IMPORTANCE_LOW)
val alertChannel = NotificationChannel(CHANNEL_ALERTS_ID, "Alertas de Compra y Venta", NotificationManager.IMPORTANCE_HIGH).apply {{ enableVibration(true) }}
val manager = getSystemService(NotificationManager::class.java)
manager.createNotificationChannel(serviceChannel)
manager.createNotificationChannel(alertChannel)
}}
}}
override fun onDestroy() {{
isRunning = false
statusLog = "Radar detenido"
onUpdateUI?.invoke()
serviceScope.cancel()
super.onDestroy()
}}
}}
"""
with open("app/src/main/java/com/radar/solana/RadarService.kt", "w") as f:
f.write(service_kt)
print("SERVICE_OK")
