package conectores;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/** Conexiones al esquema coco_chat. El SQL incluido se importa desde phpMyAdmin. */
public final class Base_Datos {
    private final String url;
    private final String usuario;
    private final String contrasena;

    public Base_Datos(String url, String usuario, String contrasena) {
        this.url = url;
        this.usuario = usuario;
        this.contrasena = contrasena;
    }

    public Connection abrir() throws SQLException {
        Connection conexion = DriverManager.getConnection(url, usuario, contrasena);
        try (var sql = conexion.createStatement()) {
            // Los DEFAULT CURRENT_TIMESTAMP usan esta zona de la sesión.
            sql.execute("SET time_zone = '+00:00'");
            return conexion;
        } catch (SQLException error) {
            conexion.close();
            throw error;
        }
    }

    public void preparar() throws SQLException {
        try (var c = abrir(); var sql = c.createStatement();
             var filas = sql.executeQuery("""
                SELECT u.password_hash, a.aceptada_en, a.menor_id, a.mayor_id, g.nombre, mg.rol,
                       i.invitado_en, mi.enviado_en, msg.enviado_en, v.ocurrido_en
                FROM usuarios u, amistades a, grupos g, miembros_grupo mg,
                     invitaciones_grupo i, mensajes_individuales mi, mensajes_grupo msg, visor v
                LIMIT 0
                """)) {
            // LIMIT 0 comprueba las tablas y columnas sin leer registros.
            filas.getMetaData();
        } catch (SQLException error) {
            throw new SQLException("Revisa la conexión e importa base_datos/coco_chat_actualizado.sql en una base vacía. "
                    + error.getMessage(), error);
        }
    }
}
