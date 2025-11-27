package com.example.demineur_multi

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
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

        // Nettoyer les anciennes parties au démarrage
        CoroutineScope(Dispatchers.IO).launch {
            FirebaseService.cleanupOldGames()
        }
    }
}
