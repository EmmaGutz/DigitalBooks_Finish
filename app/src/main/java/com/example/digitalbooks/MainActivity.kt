package com.example.digitalbooks

import android.content.Intent
import android.os.Bundle
import android.util.Patterns
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    // Solo los campos que EXISTEN en activity_main.xml
    private lateinit var etCorreoLogin: EditText
    private lateinit var etPasswordLogin: EditText
    private lateinit var btnIniciar: Button
    private lateinit var btnCrearCuenta: TextView
    private lateinit var dbHelper: DatabaseHelper
    // crear autenticación con google
    private lateinit var credentialManager: CredentialManager
    private lateinit var auth: FirebaseAuth
    private lateinit var  btnGoogle: ImageButton
    private lateinit var btnTwitter: ImageButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        // Los IDs deben coincidir con los del XML
        etCorreoLogin = findViewById(R.id.etCorreoLogin)
        etPasswordLogin = findViewById(R.id.etPasswordLogin)
        btnIniciar = findViewById(R.id.btnIniciar)
        btnCrearCuenta = findViewById(R.id.btnCrearCuenta)

        dbHelper = DatabaseHelper(this)
        btnGoogle = findViewById(R.id.btnGoogle)
        auth = FirebaseAuth.getInstance()
        credentialManager = CredentialManager.create(this)
        // Botón de iniciar sesión
        btnIniciar.setOnClickListener {
            iniciarSesion()
        }
        btnGoogle.setOnClickListener {
            iniciarSesionGoogle()
        }
        btnTwitter = findViewById(R.id.btnTwitter)
        btnTwitter.setOnClickListener {
            iniciarSesionTwitter()
        }


        // Texto "Crear una Cuenta" -> pantalla de registro
        btnCrearCuenta.setOnClickListener {
            startActivity(Intent(this, InicioSecion::class.java))
        }
    }

    // La función va FUERA de onCreate, a nivel de clase
    private fun iniciarSesion() {
        val correo = etCorreoLogin.text.toString().trim().lowercase()
        val password = etPasswordLogin.text.toString().trim()

        // 1. Campos vacíos
        if (correo.isEmpty() || password.isEmpty()) {
            Toast.makeText(this, "Por favor, complete todos los campos", Toast.LENGTH_SHORT).show()
            return
        }

        // 2. Formato de correo
        if (!Patterns.EMAIL_ADDRESS.matcher(correo).matches()) {
            etCorreoLogin.error = "Correo electrónico no válido"
            etCorreoLogin.requestFocus()
            return
        }

        // 3. Verificar en la base de datos (en segundo plano, para no congelar la pantalla)
        btnIniciar.isEnabled = false
        lifecycleScope.launch {
            val idUsuario = withContext(Dispatchers.IO) {
                dbHelper.obtenerIdUsuario(correo, password)
            }
            btnIniciar.isEnabled = true
            if (idUsuario != -1) {
                getSharedPreferences("sesion", MODE_PRIVATE).edit()
                    .putInt("id_usuario", idUsuario).apply()
                Toast.makeText(this@MainActivity, "Bienvenido", Toast.LENGTH_SHORT).show()
                startActivity(Intent(this@MainActivity, HomeActivity::class.java))
                finish()
            } else {
                // Sin finish(): el usuario debe poder reintentar
                Toast.makeText(
                    this@MainActivity, "Correo o contraseña incorrectos", Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // MÉTODO PARA AUTENTICAR EN FIREBASE (Google)
    private fun autenticarFirebase(idToken: String) {
        val credencialFirebase = GoogleAuthProvider.getCredential(idToken, null)

        auth.signInWithCredential(credencialFirebase).addOnCompleteListener(this) { inicio ->
            if (!inicio.isSuccessful) {
                Toast.makeText(this, "Error en la autenticación", Toast.LENGTH_SHORT).show()
                return@addOnCompleteListener
            }
            entrarConUsuarioFirebase(auth.currentUser)
        }
    }

    // MÉTODO PARA INICIAR SESIÓN CON TWITTER (X) A TRAVÉS DE FIREBASE
    private fun iniciarSesionTwitter() {
        val proveedor = OAuthProvider.newBuilder("oidc.x-6xlG0").build()

        // Si ya hay un inicio de sesión en curso (por ejemplo, la app se cerró a medias), se retoma
        val pendiente = auth.pendingAuthResult
        val tarea = pendiente ?: auth.startActivityForSignInWithProvider(this, proveedor)

        tarea
            .addOnSuccessListener { resultado ->
                entrarConUsuarioFirebase(resultado.user)
            }
            .addOnFailureListener { error ->
                android.util.Log.e("TWITTER_LOGIN", "Error: ${error.message}", error)
                Toast.makeText(this, "Error con Twitter: ${error.message}", Toast.LENGTH_LONG).show()
            }
    }

    // Común a Google y Twitter: crea/busca el usuario local y entra a la app
    private fun entrarConUsuarioFirebase(usuario: FirebaseUser?) {
        if (usuario == null) {
            Toast.makeText(this, "No se pudo iniciar sesión", Toast.LENGTH_SHORT).show()
            return
        }

        // Twitter puede no entregar correo: en ese caso se usa el uid como identificador único.
        val correo = usuario.email?.lowercase() ?: "${usuario.uid}@twitter.digitalbooks"
        val nombre = usuario.displayName ?: correo

        // Cada usuario tiene su propio id local (así no comparten favoritos).
        lifecycleScope.launch {
            val idUsuario = withContext(Dispatchers.IO) {
                dbHelper.obtenerOCrearUsuarioGoogle(correo, nombre)
            }
            if (idUsuario == -1) {
                Toast.makeText(this@MainActivity, "No se pudo crear la sesión", Toast.LENGTH_SHORT).show()
                return@launch
            }
            getSharedPreferences("sesion", MODE_PRIVATE).edit()
                .putInt("id_usuario", idUsuario).apply()
            Toast.makeText(this@MainActivity, "Bienvenido $nombre", Toast.LENGTH_SHORT).show()
            startActivity(Intent(this@MainActivity, HomeActivity::class.java))
            finish()
        }
    }

    // MÉTODO PARA PROCESAR LA CREDENCIAL
    private fun procesarCredencial(credential: Credential){

        if(credential is CustomCredential && credential.type ==
            GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL){

            try {
                //variable que permita identificar la credencia del usuario
                val credencialGoogle = GoogleIdTokenCredential.createFrom(credential.data)
                autenticarFirebase(credencialGoogle.idToken)


            }catch (e : GoogleIdTokenParsingException){

                Toast.makeText(this, "Credenciales incorrectas", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(this, "Tipo de credencial no compatible", Toast.LENGTH_SHORT).show()
        }
    }

    // MÉTODO PARA INICIAR SESIÓN CON GOOGLE
    private fun iniciarSesionGoogle(){

        val inicioGoogle = GetSignInWithGoogleOption.Builder(
            getString(R.string.default_web_client_id)).build()

        val solicitud = GetCredentialRequest.Builder()
            .addCredentialOption(inicioGoogle)
            .build()

        lifecycleScope.launch {
            try {
                //verificar si las credeciales se pueden usar
                val resultado = credentialManager.getCredential(context = this@MainActivity, request = solicitud)
                //prosesar credencial para saber si el usuario entra o no
                procesarCredencial(resultado.credential)
            } catch (e: GetCredentialException) {
                android.util.Log.e("GOOGLE_LOGIN", "Tipo: ${e.type} | Mensaje: ${e.message}", e)
                Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }

    }
    // Mantiene la sesión iniciada
    override fun onStart() {
        super.onStart()
        val idUsuario = getSharedPreferences("sesion", MODE_PRIVATE).getInt("id_usuario", -1)
        if (idUsuario != -1) {
            startActivity(Intent(this, HomeActivity::class.java))
            finish()
        }
    }

}