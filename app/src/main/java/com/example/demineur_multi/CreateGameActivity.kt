package com.example.demineur_multi

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.demineur_multi.databinding.ActivityCreateGameBinding
import com.example.demineur_multi.model.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class CreateGameActivity : AppCompatActivity() {
    private lateinit var binding: ActivityCreateGameBinding
    private var playerName: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCreateGameBinding.inflate(layoutInflater)
        setContentView(binding.root)

        playerName = intent.getStringExtra("PLAYER_NAME") ?: ""
        if (playerName.isEmpty()) {
            Toast.makeText(this, "Erreur: nom de joueur manquant", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        binding.btnCreate.setOnClickListener {
            createGame()
        }
    }

    private fun createGame() {
        val gameName = binding.etGameName.text.toString().trim()
        val rows = binding.etRows.text.toString().toIntOrNull() ?: 50
        val cols = binding.etCols.text.toString().toIntOrNull() ?: 50
        val mines = binding.etMines.text.toString().toIntOrNull() ?: 500

        if (gameName.isEmpty()) {
            Toast.makeText(this, "Veuillez entrer un nom de partie", Toast.LENGTH_SHORT).show()
            return
        }

        if (rows < 3 || rows > 50 || cols < 3 || cols > 50) {
            Toast.makeText(this, "La taille doit être entre 3 et 50", Toast.LENGTH_SHORT).show()
            return
        }

        val totalCells = rows * cols
        if (mines < 1 || mines >= totalCells) {
            Toast.makeText(this, "Le nombre de bombes doit être entre 1 et ${totalCells - 1}", Toast.LENGTH_SHORT).show()
            return
        }

        val player = Player(
            id = UUID.randomUUID().toString(),
            name = playerName
        )

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val gameId = MultiplayerService.createGame(gameName, rows, cols, mines, player)
                withContext(Dispatchers.Main) {
                    val intent = Intent(this@CreateGameActivity, GameActivity::class.java)
                    intent.putExtra("GAME_ID", gameId)
                    intent.putExtra("PLAYER_ID", player.id)
                    intent.putExtra("PLAYER_NAME", player.name)
                    startActivity(intent)
                    finish()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@CreateGameActivity, "Erreur: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}



