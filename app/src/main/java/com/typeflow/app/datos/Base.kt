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
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

/** Un documento, una nota o una libreta, con todo lo que se necesita para volver a abrirlo igual. */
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
    val ediciones: Int = 0,
    /** Carpeta de la biblioteca donde está; 0 es la raíz. ([carpeta] es otra cosa: dónde viven sus archivos.) */
    val lugar: Long = 0,
    val favorito: Boolean = false,
    /** Posición que le dio la persona al acomodar a mano; 0 si nunca la movió. */
    val orden: Long = 0,
    /** Última vez que se abrió. */
    val abierto: Long = 0,
    /** Momento en que se mandó a la papelera; 0 si no está ahí. */
    val borrado: Long = 0,
    /** Carpeta con la que se fue a la papelera; 0 si se eliminó por su cuenta. */
    val borradoCon: Long = 0,
    /** Color de la portada. Solo lo tienen las libretas. */
    val portada: String = ""
) {
    val esLibreta get() = tipo == Tipo.NOTA && portada.isNotEmpty()
}

/** Carpeta de la biblioteca. Puede estar dentro de otra. */
@Entity(tableName = "carpetas")
internal data class Carpeta(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nombre: String,
    /** Carpeta que la contiene; 0 es la raíz. */
    val padre: Long = 0,
    val color: String = "",
    val favorita: Boolean = false,
    val orden: Long = 0,
    val creada: Long,
    val modificada: Long,
    val borrado: Long = 0,
    val borradoCon: Long = 0
)

/** Una grabación. El sonido está en su archivo; aquí van sus datos y, si la hay, su transcripción. */
@Entity(tableName = "audios")
internal data class Audio(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nombre: String,
    /** Nombre del archivo dentro de la carpeta de audios. */
    val archivo: String,
    /** Milisegundos. */
    val duracion: Long,
    val creado: Long,
    val modificado: Long,
    /** Nota, libreta o documento al que acompaña; 0 si va suelta. */
    val trabajoId: Long = 0,
    /** Hoja de esa nota, por su identificador; vacío si acompaña a la nota entera. */
    val hoja: String = "",
    val favorito: Boolean = false,
    /** Ver [Audio.Estado]. */
    val estado: String = "",
    val idioma: String = "es",
    /** Lo que se dijo, con sus tiempos, en JSON (ver TextoConTiempos). Es lo que corrige la persona. */
    val transcripcion: String = "",
    /** El mismo contenido sin tiempos, para buscar. */
    val texto: String = "",
    val borrado: Long = 0,
    val borradoCon: Long = 0
)

/** Color guardado por la persona para escribir. */
@Entity(tableName = "colores")
internal data class ColorPropio(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nombre: String,
    /** RRGGBB, sin la almohadilla. */
    val color: String,
    val favorito: Boolean = false,
    val creado: Long,
    val usado: Long = 0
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
    /** Una nota con cero páginas acaba de abrirse y todavía no tiene nada. */
    @Query("SELECT * FROM trabajos WHERE borrado = 0 AND paginas > 0 ORDER BY modificado DESC")
    fun todos(): Flow<List<Trabajo>>

    @Query("SELECT * FROM trabajos WHERE borrado > 0 ORDER BY borrado DESC")
    fun eliminados(): Flow<List<Trabajo>>

    @Query("SELECT * FROM trabajos WHERE id = :id")
    fun observar(id: Long): Flow<Trabajo?>

    @Query("SELECT * FROM trabajos WHERE id = :id")
    suspend fun uno(id: Long): Trabajo?

    /** Todos, también los de la papelera. */
    @Query("SELECT * FROM trabajos ORDER BY creado")
    suspend fun lista(): List<Trabajo>

    @Query("SELECT carpeta FROM trabajos")
    suspend fun carpetas(): List<String>

    @Insert
    suspend fun agregar(t: Trabajo): Long

    @Update
    suspend fun actualizar(t: Trabajo)

    /** Una nota sin escribir a la que se le puso una grabación ya tiene algo: aparece en la biblioteca. */
    @Query("UPDATE trabajos SET paginas = 1 WHERE id = :id AND paginas = 0")
    suspend fun aparecer(id: Long)

    @Query("UPDATE trabajos SET paginas = :hojas, texto = :texto, modificado = :cuando WHERE id = :id")
    suspend fun anotar(id: Long, hojas: Int, texto: String, cuando: Long)

    /** Cambió su dibujo, no lo que dice: la biblioteca lo vuelve a leer y el orden de los recientes sigue igual. */
    @Query("UPDATE trabajos SET modificado = modificado + 1 WHERE id = :id")
    suspend fun redibujado(id: Long)

    /** Un documento toma el lugar de otro y el de antes queda aparte, todo o nada. */
    @Transaction
    suspend fun cambiar(nuevo: Trabajo, anterior: Trabajo) { agregar(anterior); actualizar(nuevo) }

    @Query("UPDATE trabajos SET abierto = :cuando WHERE id = :id")
    suspend fun abierto(id: Long, cuando: Long)

    @Query("UPDATE trabajos SET favorito = :si WHERE id = :id")
    suspend fun favorito(id: Long, si: Boolean)

    @Query("UPDATE trabajos SET lugar = :lugar WHERE id = :id")
    suspend fun mover(id: Long, lugar: Long)

    @Query("UPDATE trabajos SET orden = :orden WHERE id = :id")
    suspend fun ordenar(id: Long, orden: Long)

    @Query("UPDATE trabajos SET borrado = :cuando, borradoCon = :con WHERE id = :id")
    suspend fun borrar(id: Long, cuando: Long, con: Long)

    @Query("DELETE FROM trabajos WHERE id = :id")
    suspend fun eliminar(id: Long)
}

@Dao
internal interface CarpetasDao {
    @Query("SELECT * FROM carpetas WHERE borrado = 0")
    fun todas(): Flow<List<Carpeta>>

    @Query("SELECT * FROM carpetas WHERE borrado > 0 ORDER BY borrado DESC")
    fun eliminadas(): Flow<List<Carpeta>>

    /** Todas, también las de la papelera. */
    @Query("SELECT * FROM carpetas ORDER BY creada")
    suspend fun lista(): List<Carpeta>

    @Query("SELECT * FROM carpetas WHERE id = :id")
    suspend fun una(id: Long): Carpeta?

    @Insert
    suspend fun agregar(c: Carpeta): Long

    @Update
    suspend fun actualizar(c: Carpeta)

    @Query("UPDATE carpetas SET orden = :orden WHERE id = :id")
    suspend fun ordenar(id: Long, orden: Long)

    @Query("UPDATE carpetas SET borrado = :cuando, borradoCon = :con WHERE id = :id")
    suspend fun borrar(id: Long, cuando: Long, con: Long)

    @Query("DELETE FROM carpetas WHERE id = :id")
    suspend fun eliminar(id: Long)
}

@Dao
internal interface AudiosDao {
    @Query("SELECT * FROM audios WHERE borrado = 0 ORDER BY creado DESC")
    fun todos(): Flow<List<Audio>>

    @Query("SELECT * FROM audios WHERE borrado > 0 ORDER BY borrado DESC")
    fun eliminados(): Flow<List<Audio>>

    @Query("SELECT * FROM audios WHERE id = :id")
    fun observar(id: Long): Flow<Audio?>

    @Query("SELECT * FROM audios WHERE id = :id")
    suspend fun uno(id: Long): Audio?

    @Query("SELECT * FROM audios ORDER BY creado")
    suspend fun lista(): List<Audio>

    @Query("SELECT COUNT(*) FROM audios WHERE trabajoId = :trabajo AND borrado = 0")
    suspend fun cuantos(trabajo: Long): Int

    @Insert
    suspend fun agregar(a: Audio): Long

    @Update
    suspend fun actualizar(a: Audio)

    @Query("UPDATE audios SET borrado = :cuando, borradoCon = :con WHERE id = :id")
    suspend fun borrar(id: Long, cuando: Long, con: Long)

    @Query("DELETE FROM audios WHERE id = :id")
    suspend fun eliminar(id: Long)
}

@Dao
internal interface ColoresDao {
    @Query("SELECT * FROM colores ORDER BY favorito DESC, creado DESC")
    fun todos(): Flow<List<ColorPropio>>

    @Query("SELECT * FROM colores ORDER BY creado")
    suspend fun lista(): List<ColorPropio>

    @Insert
    suspend fun agregar(c: ColorPropio): Long

    @Update
    suspend fun actualizar(c: ColorPropio)

    @Query("DELETE FROM colores WHERE id = :id")
    suspend fun eliminar(id: Long)
}

@Database(entities = [Escaneo::class, Trabajo::class, Carpeta::class, Audio::class, ColorPropio::class], version = 2, exportSchema = true)
internal abstract class Base : RoomDatabase() {
    abstract fun escaneos(): EscaneosDao
    abstract fun trabajos(): TrabajosDao
    abstract fun carpetas(): CarpetasDao
    abstract fun audios(): AudiosDao
    abstract fun colores(): ColoresDao

    companion object {
        const val ARCHIVO = "typeflow.db"

        fun abrir(context: Context, archivo: String = ARCHIVO): Base =
            Room.databaseBuilder(context.applicationContext, Base::class.java, archivo).addMigrations(DE_1_A_2).build()

        /** Biblioteca, papelera, grabaciones y colores. Solo agrega: lo que ya estaba queda igual, en la raíz de la biblioteca. */
        private val DE_1_A_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (c in listOf("lugar", "favorito", "orden", "abierto", "borrado", "borradoCon")) db.execSQL("ALTER TABLE trabajos ADD COLUMN $c INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trabajos ADD COLUMN portada TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE trabajos SET abierto = modificado")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `carpetas` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `nombre` TEXT NOT NULL, `padre` INTEGER NOT NULL, `color` TEXT NOT NULL, " +
                        "`favorita` INTEGER NOT NULL, `orden` INTEGER NOT NULL, `creada` INTEGER NOT NULL, `modificada` INTEGER NOT NULL, `borrado` INTEGER NOT NULL, `borradoCon` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `audios` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `nombre` TEXT NOT NULL, `archivo` TEXT NOT NULL, `duracion` INTEGER NOT NULL, " +
                        "`creado` INTEGER NOT NULL, `modificado` INTEGER NOT NULL, `trabajoId` INTEGER NOT NULL, `hoja` TEXT NOT NULL, `favorito` INTEGER NOT NULL, `estado` TEXT NOT NULL, " +
                        "`idioma` TEXT NOT NULL, `transcripcion` TEXT NOT NULL, `texto` TEXT NOT NULL, `borrado` INTEGER NOT NULL, `borradoCon` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `colores` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `nombre` TEXT NOT NULL, `color` TEXT NOT NULL, `favorito` INTEGER NOT NULL, " +
                        "`creado` INTEGER NOT NULL, `usado` INTEGER NOT NULL)"
                )
            }
        }
    }
}
