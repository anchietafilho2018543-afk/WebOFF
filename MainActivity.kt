package app.weboff

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import app.weboff.databinding.ActivityMainBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.max

class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private var filter = 0
    private val refresh: () -> Unit = { render() }
    private val adapter = GameAdapter(onClick = { play(it) }, onLong = { options(it) })

    private class Opt(val label: String, val run: () -> Unit)

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        val dm = resources.displayMetrics
        val cols = max(2, (dm.widthPixels / dm.density / 170f).toInt())
        b.list.layoutManager = GridLayoutManager(this, cols)
        b.list.adapter = adapter

        b.fab.setOnClickListener { showAdd(null) }
        b.btnSettings.setOnClickListener { showSettings(this) }
        b.filters.setOnCheckedStateChangeListener { _, ids ->
            filter = when (ids.firstOrNull()) {
                R.id.chipOffline -> 1
                R.id.chipOnline -> 2
                else -> 0
            }
            render()
        }
        handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) {
            val t = i.getStringExtra(Intent.EXTRA_TEXT)?.trim()
            if (!t.isNullOrEmpty()) showAdd(t)
        }
    }

    override fun onStart() {
        super.onStart()
        Library.listen(refresh)
        render()
    }

    override fun onStop() {
        Library.unlisten(refresh)
        super.onStop()
    }

    private fun render() {
        val all = Library.games.toList()
        val shown = when (filter) {
            1 -> all.filter { it.offlineReady() }
            2 -> all.filter { !it.offlineReady() && it.status != Status.DOWNLOADING }
            else -> all
        }
        adapter.submit(shown)
        b.empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        b.subtitle.text = "${all.size} jogo(s) · ${all.count { it.offlineReady() }} offline"
    }

    private fun clipUrl(): String? {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim()
        return t?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private fun showAdd(prefill: String?) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        val input = EditText(this).apply {
            hint = "https://exemplo.com/jogo/"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
            setText(prefill ?: clipUrl() ?: "")
        }
        val check = CheckBox(this).apply {
            text = "Baixar para jogar offline"
            isChecked = true
        }
        box.addView(input)
        box.addView(check)
        MaterialAlertDialogBuilder(this)
            .setTitle("Adicionar jogo")
            .setView(box)
            .setPositiveButton("Adicionar") { _, _ ->
                var u = input.text.toString().trim()
                if (u.isEmpty()) return@setPositiveButton
                if (!u.contains("://")) u = "https://$u"
                if (Uri.parse(u).host.isNullOrEmpty()) {
                    toast("URL inválida.")
                } else {
                    Library.add(u, check.isChecked)
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun play(g: Game, offline: Boolean? = null) {
        if (g.status == Status.DOWNLOADING) { toast("Ainda baixando…"); return }
        val useOffline = offline ?: when (Prefs.mode) {
            1 -> true
            2 -> false
            else -> g.offlineReady()
        }
        if (useOffline && !g.offlineReady()) {
            toast("Este jogo ainda não tem cópia offline.")
            return
        }
        startActivity(
            Intent(this, GameActivity::class.java)
                .putExtra(GameActivity.EXTRA_ID, g.id)
                .putExtra(GameActivity.EXTRA_OFFLINE, useOffline),
        )
    }

    private fun options(g: Game) {
        val items = mutableListOf<Opt>()
        if (g.offlineReady()) items.add(Opt("Jogar offline") { play(g, true) })
        if (g.status != Status.DOWNLOADING) items.add(Opt("Jogar online") { play(g, false) })
        if (g.status == Status.DOWNLOADING) {
            items.add(Opt("Cancelar download") { Library.cancel(g.id) })
        } else {
            items.add(Opt(if (g.offlineReady()) "Atualizar cópia offline" else "Baixar para offline") { Library.start(g, true) })
        }
        items.add(Opt("Renomear") { rename(g) })
        items.add(Opt("Excluir") { confirmDelete(g) })
        MaterialAlertDialogBuilder(this)
            .setTitle(g.name)
            .setItems(items.map { it.label }.toTypedArray()) { _, i -> items[i].run() }
            .show()
    }

    private fun rename(g: Game) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val input = EditText(this).apply { setText(g.name); setSingleLine() }
        val box = LinearLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(input, LinearLayout.LayoutParams(-1, -2)) }
        MaterialAlertDialogBuilder(this)
            .setTitle("Renomear")
            .setView(box)
            .setPositiveButton("Salvar") { _, _ ->
                val n = input.text.toString().trim()
                if (n.isNotEmpty()) { g.name = n; Library.save(g); render() }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmDelete(g: Game) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Excluir “${g.name}”?")
            .setMessage("Os arquivos baixados também serão apagados.")
            .setPositiveButton("Excluir") { _, _ -> Library.delete(g.id) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
