package com.example.demineur_multi

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.demineur_multi.databinding.ActivityMenuBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MenuActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMenuBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMenuBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnCreateGame.setOnClickListener {
            val playerName = binding.etPlayerName.text.toString().trim()
            if (playerName.isEmpty()) {
                Toast.makeText(this, "Veuillez entrer votre pseudo", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val intent = Intent(this, CreateGameActivity::class.java)
            intent.putExtra("PLAYER_NAME", playerName)
            startActivity(intent)
        }

        binding.btnJoinGame.setOnClickListener {
            val playerName = binding.etPlayerName.text.toString().trim()
            if (playerName.isEmpty()) {
                Toast.makeText(this, "Veuillez entrer votre pseudo", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val intent = Intent(this, JoinGameActivity::class.java)
            intent.putExtra("PLAYER_NAME", playerName)
            startActivity(intent)
        }

        // Button to configure server address for phones on different networks
        binding.btnSettings.setOnClickListener {
            showServerConfigDialog()
        }

        // Cleanup old games on startup using WebSocket backend
        CoroutineScope(Dispatchers.IO).launch {
            MultiplayerService.cleanupOldGames()
        }
    }

    private fun showServerConfigDialog() {
        val input = android.widget.EditText(this).apply {
            hint = "ws://192.168.1.155:8080"
            setText("ws://192.168.1.155:8080")
        }

        AlertDialog.Builder(this)
            .setTitle("Configurer le serveur WebSocket")
            .setMessage("Entrez l'adresse du serveur (ex: ws://192.168.1.155:8080)")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                val serverUrl = input.text.toString().trim()
                if (serverUrl.isNotEmpty()) {
                    WebSocketService.setServerUrl(serverUrl)
                    Toast.makeText(this, "Serveur configuré: $serverUrl", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }
}
