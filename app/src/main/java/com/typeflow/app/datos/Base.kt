package com.typeflow.app.datos

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Una transcripción hecha con la cámara. No se guarda la fotografía, solo el texto. */
@Entity(tableName = "escaneos")
internal data class Escaneo(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val titulo: String,
    val tipo: String,
    /** Lo que devolvió Gemini, sin tocar. */
    val original: String,
    /** Lo que dejó la persona después de revisarlo; null mientras no lo cambie. */
    val corregido: String?,
    val creado: Long,
    val modificado: Long
) {
    val texto: String get() = corregido ?: original
}

/** Un documento generado o una nota, con todo lo que se necesita para volver a abrirlo igual. */
@Entity(tableName = "trabajos")
internal data class Trabajo(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val titulo: String,
    /** texto, calculo o nota */
    val tipo: String,
    val texto: String,
    val tipografia: String,
    /** molde o cursiva */
    val perfil: String,
    val fondo: String,
    val tinta: String,
    val margenes: String,
    val mate: String,
    /** Configuración completa del motor, en JSON. */
    val config: String,
    val paginas: Int,
    val carpeta: String,
    val creado: Long,
    val modificado: Long,
    val ediciones: Int = 0
)

internal object Tipo {
    const val TEXTO = "texto"
    const val CALCULO = "calculo"
    const val NOTA = "nota"
}

@Dao
internal interface EscaneosDao {
    @Query("SELECT * FROM escaneos ORDER BY creado DESC")
    fun todos(): Flow<List<Escaneo>>

    @Query("SELECT * FROM escaneos ORDER BY creado")
    suspend fun lista(): List<Escaneo>

    @Query("SELECT * FROM escaneos WHERE id = :id")
    suspend fun uno(id: Long): Escaneo?

    @Insert
    suspend fun agregar(e: Escaneo): Long

    @Update
    suspend fun actualizar(e: Escaneo)

    @Query("DELETE FROM escaneos WHERE id = :id")
    suspend fun eliminar(id: Long)

    @Query("DELETE FROM escaneos")
    suspend fun vaciar()
}

@Dao
internal interface TrabajosDao {
    @Query("SELECT * FROM trabajos ORDER BY modificado DESC")
    fun todos(): Flow<List<Trabajo>>

    @Query("SELECT * FROM trabajos WHERE id = :id")
    fun observar(id: Long): Flow<Trabajo?>

    @Query("SELECT * FROM trabajos WHERE id = :id")
    suspend fun uno(id: Long): Trabajo?

    @Query("SELECT * FROM trabajos ORDER BY creado")
    suspend fun lista(): List<Trabajo>

    @Query("SELECT carpeta FROM trabajos")
    suspend fun carpetas(): List<String>

    @Insert
    suspend fun agregar(t: Trabajo): Long

    @Update
    suspend fun actualizar(t: Trabajo)

    @Query("DELETE FROM trabajos WHERE id = :id")
    suspend fun eliminar(id: Long)
}

@Database(entities = [Escaneo::class, Trabajo::class], version = 1, exportSchema = true)
internal abstract class Base : RoomDatabase() {
    abstract fun escaneos(): EscaneosDao
    abstract fun trabajos(): TrabajosDao

    companion object {
        fun abrir(context: Context): Base =
            Room.databaseBuilder(context.applicationContext, Base::class.java, "typeflow.db").build()
    }
}
