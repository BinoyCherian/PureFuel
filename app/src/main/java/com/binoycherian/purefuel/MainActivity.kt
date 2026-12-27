package com.binoycherian.purefuel

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Night = Color(0xFF080C0A)
private val Panel = Color(0xFF121A16)
private val Green = Color(0xFF69E6A4)
private val Muted = Color(0xFF91A198)

class MainActivity : ComponentActivity() {
    private var selectedFuel by mutableStateOf("Diesel")
    private var status by mutableStateOf("Choose a fuel type and find nearby prices.")

    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        status = if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            "Location permission granted. Live station prices are coming next."
        } else {
            "Location permission is needed to find nearby stations."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Night,
                surface = Panel,
                primary = Green,
                onBackground = Color(0xFFF2F7F4),
                onSurface = Color(0xFFF2F7F4)
            )) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Night
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Text("PURE", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("FUEL", color = Green, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(40.dp))
                        Text("Find cheaper fuel.", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Text("Nearby prices. No noise.", color = Muted, fontSize = 15.sp)
                        Spacer(Modifier.height(28.dp))
                        Text("SELECT YOUR FUEL", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        listOf("Diesel", "SP95", "SP98", "E10", "E85", "GPL")
                            .chunked(3).forEach { group ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    group.forEach { fuel ->
                                        Button(
                                            onClick = { selectedFuel = fuel },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (selectedFuel == fuel) Green else Panel,
                                                contentColor = if (selectedFuel == fuel) Night else Color.White
                                            )
                                        ) { Text(fuel) }
                                    }
                                }
                            }
                        Spacer(Modifier.height(20.dp))
                        Column(
                            modifier = Modifier.fillMaxWidth()
                                .background(Panel, RoundedCornerShape(20.dp))
                                .padding(20.dp)
                        ) {
                            Text("READY WHEN YOU ARE", color = Green, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text(status, color = Color.White, fontSize = 16.sp)
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = {
                                    if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                                        checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                    ) {
                                        status = "Location permission already granted. Live station prices are coming next."
                                    } else {
                                        locationPermission.launch(arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        ))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night)
                            ) {
                                Text("Find nearby fuel", fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Text("No ads. No accounts. No tracking.", color = Muted, fontSize = 12.sp)
                        Text("Prices and map features are not connected yet.", color = Muted, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}
