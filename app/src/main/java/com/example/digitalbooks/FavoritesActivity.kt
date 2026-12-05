package com.example.digitalbooks

import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.View
import android.view.LayoutInflater
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.bumptech.glide.Glide

/**
 * Pantalla de favoritos (READ / UPDATE / DELETE del CRUD) con modo oscuro automático
 * según el sensor de luz ambiental.
 *   - Toque corto: abre la ficha del libro.
 *   - Toque largo: editar la nota o eliminar de favoritos.
 */
class FavoritesActivity : AppCompatActivity(), SensorEventListener {

    companion object {
        // Histéresis: evita que la pantalla parpadee cuando la luz está cerca del límite.
        private const val LUX_ENTRAR_OSCURO = 15f
        private const val LUX_SALIR_OSCURO = 30f
    }

    private lateinit var dbHelper: DatabaseHelper
    private lateinit var raiz: View
    private lateinit var gridFavoritos: GridLayout
    private lateinit var mensajeVacio: TextView
    private lateinit var btnVolver: TextView
    private lateinit var tvTitulo: TextView
    private lateinit var tvLuz: TextView

    private var favoritos: List<DatabaseHelper.Favorito> = emptyList()

    // Sensor de luz
    private lateinit var sensorManager: SensorManager
    private var sensorLuz: Sensor? = null
    private var modoOscuro = false

    private val idUsuario: Int
        get() = getSharedPreferences("sesion", MODE_PRIVATE).getInt("id_usuario", -1)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_favorites)
        raiz = findViewById(R.id.main)
        ViewCompat.setOnApplyWindowInsetsListener(raiz) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        dbHelper = DatabaseHelper(this)
        gridFavoritos = findViewById(R.id.gridFavoritos)
        mensajeVacio = findViewById(R.id.tvSinFavoritos)
        btnVolver = findViewById(R.id.btnVolverFavoritos)
        tvTitulo = findViewById(R.id.tvTituloFavoritos)
        tvLuz = findViewById(R.id.tvLuz)

        btnVolver.setOnClickListener { finish() }

        // Sensor de luz
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        sensorLuz = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
        if (sensorLuz == null) {
            tvLuz.text = "Este dispositivo no tiene sensor de luz"
        }
        aplicarModo(false)
    }

    // Se recarga al volver: el usuario pudo quitar un favorito desde la ficha.
    override fun onResume() {
        super.onResume()
        cargarFavoritos()
        sensorLuz?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    // El sensor se apaga al salir de la pantalla para no gastar batería.
    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
    }

    // ------------------------------------------------------------ sensor de luz

    override fun onSensorChanged(event: SensorEvent) {
        val lux = event.values[0]
        val oscuro = if (modoOscuro) lux < LUX_SALIR_OSCURO else lux < LUX_ENTRAR_OSCURO
        if (oscuro != modoOscuro) aplicarModo(oscuro)
        tvLuz.text = "Luz ambiental: ${lux.toInt()} lx · " +
            if (modoOscuro) "modo oscuro" else "modo claro"
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // Cambia los colores de esta pantalla (no afecta a las demás).
    private fun aplicarModo(oscuro: Boolean) {
        modoOscuro = oscuro
        val fondo = if (oscuro) 0xFF121212.toInt() else 0xFFFFFFFF.toInt()
        val texto = if (oscuro) 0xFFEDEDED.toInt() else 0xFF202020.toInt()
        val secundario = if (oscuro) 0xFFB5B5B5.toInt() else 0xFF4B4B4B.toInt()
        val divisor = if (oscuro) 0xFF333333.toInt() else 0xFFE1E1E1.toInt()

        raiz.setBackgroundColor(fondo)
        btnVolver.setTextColor(texto)
        tvTitulo.setTextColor(texto)
        tvLuz.setTextColor(secundario)
        mensajeVacio.setTextColor(secundario)
        // Iconos de la barra de estado oscuros sobre fondo claro y viceversa
        WindowCompat.getInsetsController(window, raiz).isAppearanceLightStatusBars = !oscuro
        // Se vuelven a dibujar las tarjetas con los colores del modo
        mostrarFavoritos()
    }

    // ------------------------------------------------------------ CRUD

    // READ
    private fun cargarFavoritos() {
        favoritos = dbHelper.obtenerFavoritos(idUsuario)
        mostrarFavoritos()
    }

    // Dibuja una tarjeta por cada favorito en la cuadrícula
    private fun mostrarFavoritos() {
        gridFavoritos.removeAllViews()

        mensajeVacio.visibility = if (favoritos.isEmpty()) View.VISIBLE else View.GONE
        gridFavoritos.visibility = if (favoritos.isEmpty()) View.GONE else View.VISIBLE

        val colorTitulo = if (modoOscuro) 0xFFEDEDED.toInt() else 0xFF202020.toInt()
        val colorAutor = if (modoOscuro) 0xFFB5B5B5.toInt() else 0xFF4B4B4B.toInt()
        val colorNota = if (modoOscuro) 0xFFC9A6F0.toInt() else 0xFF7A39B8.toInt()

        for (libro in favoritos) {
            val vista = LayoutInflater.from(this)
                .inflate(R.layout.item_favorito, gridFavoritos, false)

            val tvTituloLibro = vista.findViewById<TextView>(R.id.tvTituloFavorito)
            val tvAutorLibro = vista.findViewById<TextView>(R.id.tvAutorFavorito)
            val tvNota = vista.findViewById<TextView>(R.id.tvNotaFavorito)

            tvTituloLibro.text = libro.titulo
            tvTituloLibro.setTextColor(colorTitulo)
            tvAutorLibro.text = libro.autor
            tvAutorLibro.setTextColor(colorAutor)
            if (libro.nota.isNotBlank()) {
                tvNota.text = "Nota: ${libro.nota}"
                tvNota.setTextColor(colorNota)
                tvNota.visibility = View.VISIBLE
            }

            Glide.with(this)
                .load(libro.portada)
                .placeholder(R.drawable.home_book_placeholder)
                .into(vista.findViewById<ImageView>(R.id.imgPortadaFavorito))

            // Dos columnas del mismo ancho
            vista.layoutParams = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply { width = 0 }

            // Toque corto: detalle. Toque largo: editar nota / eliminar.
            vista.setOnClickListener { abrirDetalle(libro) }
            vista.setOnLongClickListener {
                mostrarOpciones(libro)
                true
            }

            gridFavoritos.addView(vista)
        }
    }

    private fun mostrarOpciones(libro: DatabaseHelper.Favorito) {
        AlertDialog.Builder(this)
            .setTitle(libro.titulo)
            .setItems(arrayOf("Editar nota", "Eliminar de favoritos")) { _, opcion ->
                when (opcion) {
                    0 -> editarNota(libro)
                    1 -> eliminarFavorito(libro)
                }
            }
            .show()
    }

    // UPDATE
    private fun editarNota(libro: DatabaseHelper.Favorito) {
        val campo = EditText(this).apply {
            setText(libro.nota)
            hint = "Escribe una nota sobre este libro"
            setSelection(text.length)
        }
        val margen = (20 * resources.displayMetrics.density).toInt()
        val contenedor = FrameLayout(this).apply {
            setPadding(margen, margen / 2, margen, 0)
            addView(campo)
        }

        AlertDialog.Builder(this)
            .setTitle("Nota")
            .setView(contenedor)
            .setPositiveButton("Guardar") { _, _ ->
                val nota = campo.text.toString().trim()
                if (dbHelper.actualizarNotaFavorito(idUsuario, libro.titulo, nota)) {
                    Toast.makeText(this, "Nota guardada", Toast.LENGTH_SHORT).show()
                    cargarFavoritos()
                } else {
                    Toast.makeText(this, "No se pudo guardar la nota", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // DELETE
    private fun eliminarFavorito(libro: DatabaseHelper.Favorito) {
        if (dbHelper.eliminarLibroFavorito(idUsuario, libro.titulo)) {
            Toast.makeText(this, "Quitado de favoritos", Toast.LENGTH_SHORT).show()
            cargarFavoritos()
        } else {
            Toast.makeText(this, "No se pudo eliminar", Toast.LENGTH_SHORT).show()
        }
    }

    private fun abrirDetalle(libro: DatabaseHelper.Favorito) {
        startActivity(Intent(this, DetailsActivity::class.java).apply {
            putExtra("TituloLibro", libro.titulo)
            putExtra("AutoresLibro", libro.autor)
            putExtra("EnlaceLibro", libro.enlace)
            putExtra("PortadaLibro", libro.portada)
        })
    }
}
