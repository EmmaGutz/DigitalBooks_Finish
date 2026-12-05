package com.example.digitalbooks

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition

class DetailsActivity : AppCompatActivity() {

    companion object {
        // Datos de la notificación
        private const val CANAL_ID = "Canal general"
        private const val NOTIFICACION_GUARDAR = 1
        private const val CODIGO_PERMISO = 100
    }

    private lateinit var imgPortadaDetalle: ImageView
    private lateinit var tvTituloDetalle: TextView
    private lateinit var tvAutorDetalle: TextView
    private lateinit var tvInfoDetalle: TextView
    private lateinit var btnGuardar: Button
    private lateinit var btnVerLibro: Button
    private lateinit var btnVolver: TextView

    // Instancia de nuestra base de datos
    private lateinit var dbHelper: DatabaseHelper
    private var estaGuardado = false

    // ID del usuario actual (se guarda en SharedPreferences al iniciar sesión)
    private var idUsuarioActual = -1

    // Datos de la notificación pendiente si Android solicita permiso
    private var tituloPendiente = ""
    private var mensajePendiente = ""
    private var idPendiente = 0
    private var portadaPendiente: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_details)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                systemBars.bottom
            )
            insets
        }

        // Inicializar el DatabaseHelper
        dbHelper = DatabaseHelper(this)
        idUsuarioActual = getSharedPreferences("sesion", MODE_PRIVATE)
            .getInt("id_usuario", -1)

        imgPortadaDetalle = findViewById(R.id.imgPortadaDetalle)
        tvTituloDetalle = findViewById(R.id.tvTituloDetalle)
        tvAutorDetalle = findViewById(R.id.tvAutorDetalle)
        tvInfoDetalle = findViewById(R.id.tvInfoDetalle)
        btnGuardar = findViewById(R.id.btnGuardar)
        btnVerLibro = findViewById(R.id.btnVerLibro)
        btnVolver = findViewById(R.id.btnVolver)

        btnVolver.setOnClickListener { finish() }

        crearCanalNoti()
        mostrarInformacionLibro()
    }

    private fun mostrarInformacionLibro() {
        val titulo = intent.getStringExtra("TituloLibro") ?: "Sin título"
        val autores = intent.getStringExtra("AutoresLibro") ?: "Autor desconocido"
        val enlace = intent.getStringExtra("EnlaceLibro") ?: ""
        val portada = intent.getStringExtra("PortadaLibro") ?: ""
        val anio = intent.getStringExtra("AnioLibro") ?: ""
        val paginas = intent.getIntExtra("PaginasLibro", 0)
        val fuente = intent.getStringExtra("FuenteLibro")

        tvTituloDetalle.text = titulo
        tvAutorDetalle.text = autores

        // Verificar en la base de datos si este libro ya es favorito de este usuario
        estaGuardado = dbHelper.existeLibroFavorito(idUsuarioActual, titulo)
        actualizarBotonGuardar()

        val detalles = ArrayList<String>()
        if (anio.isNotBlank()) detalles.add("Año de publicación: $anio")
        if (paginas > 0) detalles.add("Páginas: $paginas")
        if (!fuente.isNullOrBlank()) detalles.add("Fuente: $fuente")

        tvInfoDetalle.text = if (detalles.isEmpty()) {
            "Sin más detalles disponibles"
        } else {
            detalles.joinToString("\n")
        }

        if (portada.isNotBlank()) {
            Glide.with(this)
                .load(portada.replace("-M.jpg", "-L.jpg"))
                .into(imgPortadaDetalle)
        }

        btnGuardar.setOnClickListener {
            if (!estaGuardado) {
                // Intentar guardar en la base de datos
                val guardadoExitoso = dbHelper.guardarLibroFavorito(
                    idUsuario = idUsuarioActual,
                    titulo = titulo,
                    autor = autores,
                    portada = portada,
                    enlace = enlace
                )

                if (guardadoExitoso) {
                    estaGuardado = true
                    actualizarBotonGuardar()
                    Toast.makeText(
                        this,
                        "\"$titulo\" guardado en favoritos",
                        Toast.LENGTH_SHORT
                    ).show()
                    mostrarNotiFa(titulo, autores, portada)
                } else {
                    Toast.makeText(
                        this,
                        "Error al guardar el libro",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } else {
                // Eliminar de la base de datos si ya estaba guardado
                val eliminadoExitoso =
                    dbHelper.eliminarLibroFavorito(idUsuarioActual, titulo)

                if (eliminadoExitoso) {
                    estaGuardado = false
                    actualizarBotonGuardar()
                    Toast.makeText(
                        this,
                        "\"$titulo\" quitado de favoritos",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        this,
                        "Error al quitar de favoritos",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        btnVerLibro.setOnClickListener {
            if (enlace.isBlank()) {
                Toast.makeText(this, "Enlace no disponible", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(enlace)))
            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    "No se encontró una aplicación para abrir el enlace",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun actualizarBotonGuardar() {
        if (estaGuardado) {
            btnGuardar.text = "Guardado"
            btnGuardar.setCompoundDrawablesRelativeWithIntrinsicBounds(
                R.drawable.ic_guardado, 0, 0, 0
            )
        } else {
            btnGuardar.text = "Guardar libro"
            btnGuardar.setCompoundDrawablesRelativeWithIntrinsicBounds(
                R.drawable.ic_no_guardado, 0, 0, 0
            )
        }
    }

    // Crear el canal de notificación (necesario desde Android 8.0)
    private fun crearCanalNoti() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(
                CANAL_ID,
                "Canal general",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Canal de notificaciones de DigitalBooks"
            }

            val adminNotification =
                getSystemService(NotificationManager::class.java)
            adminNotification.createNotificationChannel(canal)
        }
    }

    // Notificación SOLO cuando se guarda un libro en favoritos.
    // Se descarga la portada para usarla como imagen grande de la notificación.
    private fun mostrarNotiFa(titulo: String, autor: String, portada: String) {
        val mensaje = "\"$titulo\" de $autor se agregó a tus favoritos"

        if (portada.isBlank()) {
            enviarNotificacion(NOTIFICACION_GUARDAR, "Libro guardado", mensaje, null)
            return
        }

        Glide.with(applicationContext)
            .asBitmap()
            .load(portada)
            .into(object : CustomTarget<Bitmap>() {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    enviarNotificacion(NOTIFICACION_GUARDAR, "Libro guardado", mensaje, resource)
                }

                override fun onLoadFailed(errorDrawable: Drawable?) {
                    // Sin portada, la notificación se muestra igual
                    enviarNotificacion(NOTIFICACION_GUARDAR, "Libro guardado", mensaje, null)
                }

                override fun onLoadCleared(placeholder: Drawable?) {}
            })
    }

    // Comprueba el permiso y envía la notificación correspondiente
    private fun enviarNotificacion(
        id: Int,
        titulo: String,
        mensaje: String,
        portada: Bitmap?
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            tituloPendiente = titulo
            mensajePendiente = mensaje
            idPendiente = id
            portadaPendiente = portada

            ActivityCompat.requestPermissions(
                this,
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                CODIGO_PERMISO
            )
            return
        }

        enviarNotificacionFinal(id, titulo, mensaje, portada)
    }

    // Construye y muestra la notificación (personalizada)
    private fun enviarNotificacionFinal(
        id: Int,
        titulo: String,
        mensaje: String,
        portada: Bitmap?
    ) {
        // Al tocarla abre la pantalla de favoritos
        val abrirFavoritos = PendingIntent.getActivity(
            this,
            0,
            Intent(this, FavoritesActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val constructor = NotificationCompat.Builder(this, CANAL_ID)
            .setSmallIcon(R.drawable.ic_guardado)
            .setContentTitle(titulo)
            .setContentText(mensaje)
            .setStyle(NotificationCompat.BigTextStyle().bigText(mensaje))
            .setColor(0xFF7A39B8.toInt())
            .setContentIntent(abrirFavoritos)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)

        if (portada != null) constructor.setLargeIcon(portada)

        NotificationManagerCompat.from(this).notify(id, constructor.build())
    }

    // Recibe la respuesta del permiso de notificaciones
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == CODIGO_PERMISO) {
            if (grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            ) {
                enviarNotificacionFinal(
                    idPendiente,
                    tituloPendiente,
                    mensajePendiente,
                    portadaPendiente
                )
            } else {
                Toast.makeText(
                    this,
                    "No se autorizó el permiso de notificaciones",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
}
