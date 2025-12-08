package com.example.demineur_multi

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.demineur_multi.databinding.ActivityJoinGameBinding
import com.example.demineur_multi.databinding.ItemGameListBinding
import com.example.demineur_multi.model.Game
import com.example.demineur_multi.model.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class JoinGameActivity : AppCompatActivity() {
    private lateinit var binding: ActivityJoinGameBinding
    private var playerName: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityJoinGameBinding.inflate(layoutInflater)
        setContentView(binding.root)

        playerName = intent.getStringExtra("PLAYER_NAME") ?: ""
        if (playerName.isEmpty()) {
            Toast.makeText(this, "Erreur: nom de joueur manquant", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        binding.rvGames.layoutManager = LinearLayoutManager(this)
        loadGames()
    }

    private fun loadGames() {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val games = MultiplayerService.getAvailableGames()
                withContext(Dispatchers.Main) {
                    if (games.isEmpty()) {
                        binding.rvGames.visibility = View.GONE
                        binding.tvNoGames.visibility = View.VISIBLE
                    } else {
                        binding.rvGames.visibility = View.VISIBLE
                        binding.tvNoGames.visibility = View.GONE
                        binding.rvGames.adapter = GameListAdapter(games) { game ->
                            joinGame(game)
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@JoinGameActivity, "Erreur: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun joinGame(game: Game) {
        val player = Player(
            id = UUID.randomUUID().toString(),
            name = playerName
        )

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val success = MultiplayerService.joinGame(game.id, player)
                withContext(Dispatchers.Main) {
                    if (success) {
                        val intent = Intent(this@JoinGameActivity, GameActivity::class.java)
                        intent.putExtra("GAME_ID", game.id)
                        intent.putExtra("PLAYER_ID", player.id)
                        intent.putExtra("PLAYER_NAME", player.name)
                        startActivity(intent)
                        finish()
                    } else {
                        Toast.makeText(this@JoinGameActivity, "Impossible de rejoindre la partie", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@JoinGameActivity, "Erreur: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private class GameListAdapter(
        private val games: List<Game>,
        private val onGameClick: (Game) -> Unit
    ) : RecyclerView.Adapter<GameListAdapter.ViewHolder>() {

        class ViewHolder(val binding: ItemGameListBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemGameListBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val game = games[position]
            holder.binding.tvGameName.text = game.name.ifEmpty { "Partie sans nom" }
            holder.binding.tvGameInfo.text = "${game.rows}x${game.cols} • ${game.totalMines} bombes • ${game.players.size} joueur(s)"
            holder.itemView.setOnClickListener { onGameClick(game) }
        }

        override fun getItemCount() = games.size
    }
}




