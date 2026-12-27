package com.radar.solana

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    private val requestPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { RadarDashboard() }
    }
}

@Composable
fun RadarDashboard() {
    val context = LocalContext.current
    var status by remember { mutableStateOf(RadarService.statusLog) }
    var gems by remember { mutableStateOf(RadarService.detectedGems.toList()) }

    DisposableEffect(Unit) {
        RadarService.onUpdateUI = {
            status = RadarService.statusLog
            gems = RadarService.detectedGems.toList()
        }
        onDispose { RadarService.onUpdateUI = null }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0D1117))
            .padding(16.dp)
    ) {
        Text("Solana News Radar", color = Color(0xFF14F195), fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Creador <=5% | Top10 <=20% | Anti-Bundling + Alerta Venta", color = Color.Gray, fontSize = 12.sp)
        Spacer(modifier = Modifier.height(16.dp))

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF161B22)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Estado: $status", color = Color.White, fontSize = 14.sp)
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            val intent = Intent(context, RadarService::class.java)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
                            else context.startService(intent)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF14F195)),
                        modifier = Modifier.weight(1f)
                    ) { Text("Encender Radar", color = Color.Black, fontWeight = FontWeight.Bold) }

                    Button(
                        onClick = {
                            val intent = Intent(context, RadarService::class.java).apply { action = "STOP" }
                            context.startService(intent)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDA3633)),
                        modifier = Modifier.weight(1f)
                    ) { Text("Detener", color = Color.White, fontWeight = FontWeight.Bold) }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { RadarService.triggerTestAlert(context) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Simular Alerta de Prueba", color = Color(0xFF58A6FF), fontSize = 12.sp) }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text("Monedas Detectadas (${gems.size})", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(gems) { gem -> GemCard(gem, context) }
        }
    }
}

@Composable
fun GemCard(gem: GemAlert, context: Context) {
    val uDex = "https://" + "https://dexscreener.com" + gem.ca
    val uBuy = "https://" + "jup.ag/swap/SOL-" + gem.ca
    val uSell = "https://" + "jup.ag/swap/" + gem.ca + "-SOL"

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1F242D)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${gem.name} ($${gem.symbol})", color = Color(0xFF14F195), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Vol 5m: $${gem.volume5m.toInt()}", color = Color(0xFF58A6FF), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text("CA: ${gem.ca}", color = Color.LightGray, fontSize = 11.sp)
            Text("MCap: $${gem.mcap.toInt()} | Liq: $${gem.liquidity.toInt()} | ${gem.securityInfo}", color = Color.Gray, fontSize = 12.sp)
            Text(
                text = if (gem.exitAlertSent) "ALERTA DE VENTA DISPARADA" else "Vigilando sobreventa cada 8s...",
                color = if (gem.exitAlertSent) Color(0xFFFF7B72) else Color(0xFF3FB950),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("CA", gem.ca))
                        Toast.makeText(context, "CA Copiado", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) { Text("Copiar", color = Color.White, fontSize = 11.sp) }

                Button(
                    onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uDex))) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF238636)),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) { Text("Grafico", color = Color.White, fontSize = 11.sp) }

                Button(
                    onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uBuy))) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8957E5)),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) { Text("Comprar", color = Color.White, fontSize = 11.sp) }

                Button(
                    onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uSell))) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDA3633)),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) { Text("Vender", color = Color.White, fontSize = 11.sp) }
            }
        }
    }
}
