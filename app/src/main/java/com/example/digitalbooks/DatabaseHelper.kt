package com.example.digitalbooks

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Build
import android.util.Base64
import android.util.Log
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class DatabaseHelper(context: Context) : SQLiteOpenHelper(
    context,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {

    /** Libro guardado por un usuario. */
    data class Favorito(
        val titulo: String,
        val autor: String,
        val portada: String,
        val enlace: String,
        val nota: String = ""
    )

    companion object {
        private const val TAG = "DatabaseHelper"
        private const val DATABASE_NAME = "DigitalBooks.db"
        private const val DATABASE_VERSION = 5

        // Tabla de usuarios
        private const val TABLE_USUARIOS = "usuarios"
        private const val COLUMN_ID = "id"
        private const val COLUMN_NOMBRE = "nombre"
        private const val COLUMN_CORREO = "correo"
        private const val COLUMN_PASSWORD = "password"

        // Tabla de libros favoritos
        private const val TABLE_LIBROS_FAVORITOS = "favoritos"
        private const val COLUMN_ID_FAVORITO = "id_favorito"
        private const val COLUMN_ID_USUARIO = "id_usuario"
        private const val COLUMN_TITULO = "titulo"
        private const val COLUMN_AUTOR = "autor"
        private const val COLUMN_PORTADA = "portada"
        private const val COLUMN_ENLACE = "enlace"
        private const val COLUMN_NOTA = "nota"

        // Parámetros del hash de contraseñas
        private const val ITERACIONES = 100_000
        private const val BITS_HASH = 256
        private const val BYTES_SAL = 16

        private val CREATE_TABLE_USUARIOS = """
            CREATE TABLE $TABLE_USUARIOS (
                $COLUMN_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COLUMN_NOMBRE TEXT NOT NULL,
                $COLUMN_CORREO TEXT NOT NULL UNIQUE,
                $COLUMN_PASSWORD TEXT NOT NULL
            )
        """

        private val CREATE_TABLE_LIBROS_FAVORITOS = """
            CREATE TABLE $TABLE_LIBROS_FAVORITOS (
                $COLUMN_ID_FAVORITO INTEGER PRIMARY KEY AUTOINCREMENT,
                $COLUMN_ID_USUARIO INTEGER NOT NULL,
                $COLUMN_TITULO TEXT NOT NULL,
                $COLUMN_AUTOR TEXT NOT NULL,
                $COLUMN_PORTADA TEXT NOT NULL,
                $COLUMN_ENLACE TEXT NOT NULL,
                $COLUMN_NOTA TEXT NOT NULL DEFAULT '',
                UNIQUE($COLUMN_ID_USUARIO, $COLUMN_TITULO)
            )
        """
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(CREATE_TABLE_USUARIOS)
        db.execSQL(CREATE_TABLE_LIBROS_FAVORITOS)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Cada cambio se aplica solo si la base viene de una versión anterior,
        // así no se pierden datos que no hacía falta tocar.
        if (oldVersion < 3) {
            // Favoritos cambió de estructura (UNIQUE, sin FOREIGN KEY).
            db.execSQL("DROP TABLE IF EXISTS $TABLE_LIBROS_FAVORITOS")
            db.execSQL(CREATE_TABLE_LIBROS_FAVORITOS)
        } else if (oldVersion < 5) {
            // Versión 5: los favoritos ahora tienen una nota personal (UPDATE del CRUD).
            db.execSQL(
                "ALTER TABLE $TABLE_LIBROS_FAVORITOS ADD COLUMN $COLUMN_NOTA TEXT NOT NULL DEFAULT ''"
            )
        }
        if (oldVersion < 4) {
            // Hasta la versión 3 las contraseñas se guardaban en texto plano.
            migrarContrasenasAHash(db)
        }
    }

    // ---------------------------------------------------------------- usuarios

    fun registrarUsuario(nombre: String, correo: String, password: String): Boolean {
        val datos = ContentValues().apply {
            put(COLUMN_NOMBRE, nombre)
            put(COLUMN_CORREO, correo)
            put(COLUMN_PASSWORD, hashearPassword(password))
        }
        // insert() devuelve -1 si el correo ya existe (UNIQUE) o si falla.
        return writableDatabase.insert(TABLE_USUARIOS, null, datos) != -1L
    }

    /** Devuelve el id del usuario si el correo y la contraseña son correctos, o -1. */
    fun obtenerIdUsuario(correo: String, password: String): Int {
        readableDatabase.rawQuery(
            "SELECT $COLUMN_ID, $COLUMN_PASSWORD FROM $TABLE_USUARIOS WHERE $COLUMN_CORREO = ?",
            arrayOf(correo)
        ).use { cursor ->
            if (!cursor.moveToFirst()) return -1
            return if (verificarPassword(password, cursor.getString(1))) cursor.getInt(0) else -1
        }
    }

    /**
     * Los usuarios de Google también tienen fila en la tabla, para que cada uno
     * tenga su propio id y sus propios favoritos. Devuelve -1 si algo falla.
     */
    fun obtenerOCrearUsuarioGoogle(correo: String, nombre: String): Int {
        val db = writableDatabase
        db.rawQuery(
            "SELECT $COLUMN_ID FROM $TABLE_USUARIOS WHERE $COLUMN_CORREO = ?",
            arrayOf(correo)
        ).use { cursor ->
            if (cursor.moveToFirst()) return cursor.getInt(0)
        }
        val datos = ContentValues().apply {
            put(COLUMN_NOMBRE, nombre)
            put(COLUMN_CORREO, correo)
            // Contraseña aleatoria: esta cuenta solo se usa entrando con Google.
            put(COLUMN_PASSWORD, hashearPassword(UUID.randomUUID().toString()))
        }
        return db.insert(TABLE_USUARIOS, null, datos).toInt()
    }

    // ---------------------------------------------------------------- favoritos

    fun guardarLibroFavorito(
        idUsuario: Int,
        titulo: String,
        autor: String,
        portada: String,
        enlace: String
    ): Boolean {
        return try {
            val datos = ContentValues().apply {
                put(COLUMN_ID_USUARIO, idUsuario)
                put(COLUMN_TITULO, titulo)
                put(COLUMN_AUTOR, autor)
                put(COLUMN_PORTADA, portada)
                put(COLUMN_ENLACE, enlace)
            }
            val resultado = writableDatabase.insertWithOnConflict(
                TABLE_LIBROS_FAVORITOS, null, datos, SQLiteDatabase.CONFLICT_IGNORE
            )
            // -1 = ya existía o falló; si ya existía se da por guardado.
            resultado != -1L || existeLibroFavorito(idUsuario, titulo)
        } catch (e: Exception) {
            Log.e(TAG, "Error al guardar favorito", e)
            false
        }
    }

    fun eliminarLibroFavorito(idUsuario: Int, titulo: String): Boolean {
        return try {
            writableDatabase.delete(
                TABLE_LIBROS_FAVORITOS,
                "$COLUMN_ID_USUARIO = ? AND $COLUMN_TITULO = ?",
                arrayOf(idUsuario.toString(), titulo)
            ) > 0
        } catch (e: Exception) {
            Log.e(TAG, "Error al eliminar favorito", e)
            false
        }
    }

    /** UPDATE del CRUD: cambia la nota personal de un favorito. */
    fun actualizarNotaFavorito(idUsuario: Int, titulo: String, nota: String): Boolean {
        return try {
            val datos = ContentValues().apply { put(COLUMN_NOTA, nota) }
            writableDatabase.update(
                TABLE_LIBROS_FAVORITOS,
                datos,
                "$COLUMN_ID_USUARIO = ? AND $COLUMN_TITULO = ?",
                arrayOf(idUsuario.toString(), titulo)
            ) > 0
        } catch (e: Exception) {
            Log.e(TAG, "Error al actualizar la nota", e)
            false
        }
    }

    fun existeLibroFavorito(idUsuario: Int, titulo: String): Boolean {
        return try {
            readableDatabase.rawQuery(
                "SELECT $COLUMN_TITULO FROM $TABLE_LIBROS_FAVORITOS " +
                    "WHERE $COLUMN_ID_USUARIO = ? AND $COLUMN_TITULO = ?",
                arrayOf(idUsuario.toString(), titulo)
            ).use { it.moveToFirst() }
        } catch (e: Exception) {
            Log.e(TAG, "Error al consultar favorito", e)
            false
        }
    }

    /** Favoritos del usuario, del más reciente al más antiguo. */
    fun obtenerFavoritos(idUsuario: Int): List<Favorito> {
        val lista = ArrayList<Favorito>()
        try {
            readableDatabase.rawQuery(
                "SELECT $COLUMN_TITULO, $COLUMN_AUTOR, $COLUMN_PORTADA, $COLUMN_ENLACE, $COLUMN_NOTA " +
                    "FROM $TABLE_LIBROS_FAVORITOS WHERE $COLUMN_ID_USUARIO = ? " +
                    "ORDER BY $COLUMN_ID_FAVORITO DESC",
                arrayOf(idUsuario.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    lista.add(
                        Favorito(
                            cursor.getString(0),
                            cursor.getString(1),
                            cursor.getString(2),
                            cursor.getString(3),
                            cursor.getString(4) ?: ""
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error al leer favoritos", e)
        }
        return lista
    }

    // ------------------------------------------------------ contraseñas con hash

    // PBKDF2 con SHA-256 existe desde Android 8 (API 26); antes, SHA-1.
    private fun algoritmoPreferido() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) "PBKDF2WithHmacSHA256"
        else "PBKDF2WithHmacSHA1"

    private fun derivar(password: String, sal: ByteArray, algoritmo: String): ByteArray {
        val especificacion = PBEKeySpec(password.toCharArray(), sal, ITERACIONES, BITS_HASH)
        return SecretKeyFactory.getInstance(algoritmo).generateSecret(especificacion).encoded
    }

    /** Formato guardado: algoritmo:sal:hash (sal y hash en Base64). */
    private fun hashearPassword(password: String): String {
        val sal = ByteArray(BYTES_SAL).also { SecureRandom().nextBytes(it) }
        val algoritmo = algoritmoPreferido()
        val hash = derivar(password, sal, algoritmo)
        return "$algoritmo:${Base64.encodeToString(sal, Base64.NO_WRAP)}:" +
            Base64.encodeToString(hash, Base64.NO_WRAP)
    }

    private fun verificarPassword(password: String, guardado: String): Boolean {
        val partes = guardado.split(":")
        if (partes.size != 3) return false
        return try {
            val sal = Base64.decode(partes[1], Base64.NO_WRAP)
            val esperado = Base64.decode(partes[2], Base64.NO_WRAP)
            MessageDigest.isEqual(derivar(password, sal, partes[0]), esperado)
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo verificar la contraseña", e)
            false
        }
    }

    private fun migrarContrasenasAHash(db: SQLiteDatabase) {
        val pendientes = ArrayList<Pair<Int, String>>()
        db.rawQuery("SELECT $COLUMN_ID, $COLUMN_PASSWORD FROM $TABLE_USUARIOS", null).use { c ->
            while (c.moveToNext()) pendientes.add(c.getInt(0) to c.getString(1))
        }
        pendientes.forEach { (id, claveEnTextoPlano) ->
            val valores = ContentValues().apply {
                put(COLUMN_PASSWORD, hashearPassword(claveEnTextoPlano))
            }
            db.update(TABLE_USUARIOS, valores, "$COLUMN_ID = ?", arrayOf(id.toString()))
        }
    }
}
