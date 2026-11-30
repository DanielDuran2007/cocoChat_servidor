package conectores;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import protocolo.Protocolo.Fila;

/** Solo las membresías confirmadas dan acceso a los mensajes de grupo. */
public final class MensajesGrupoCrud {
    private static final String VISTA = """
        SELECT m.id, CONCAT_WS(' ', u.nombre, u.apellidos),
            CONCAT(m.remitente_id, ' | ', m.enviado_en, ' | ', m.contenido)
        FROM mensajes_grupo m JOIN usuarios u ON u.id = m.remitente_id
        JOIN miembros_grupo acceso ON acceso.grupo_id = m.grupo_id AND acceso.usuario_id = ?
        """;

    public boolean crear(Connection c, int grupo, int remitente, String contenido) throws SQLException {
        return Sql.cambiar(c, """
            INSERT INTO mensajes_grupo(grupo_id, remitente_id, contenido)
            SELECT grupo_id, usuario_id, ? FROM miembros_grupo WHERE grupo_id = ? AND usuario_id = ?
            """, contenido, grupo, remitente) == 1;
    }

    public Fila consultar(Connection c, int id, int usuario) throws SQLException {
        return Sql.filas(c, VISTA + "WHERE m.id = ?", usuario, id).stream().findFirst().orElse(null);
    }

    public List<Fila> historial(Connection c, int grupo, int usuario) throws SQLException {
        List<Fila> filas = Sql.filas(c, VISTA + """
            WHERE m.grupo_id = ? ORDER BY m.enviado_en DESC, m.id DESC LIMIT 200
            """, usuario, grupo);
        Collections.reverse(filas);
        return filas;
    }

    public boolean actualizar(Connection c, int id, int remitente, String contenido) throws SQLException {
        return Sql.cambiar(c, """
            UPDATE mensajes_grupo m JOIN miembros_grupo acceso
              ON acceso.grupo_id = m.grupo_id AND acceso.usuario_id = m.remitente_id
            SET m.contenido = ? WHERE m.id = ? AND m.remitente_id = ?
            """, contenido, id, remitente) == 1;
    }

    public boolean eliminar(Connection c, int id, int remitente) throws SQLException {
        return Sql.cambiar(c, """
            DELETE m FROM mensajes_grupo m JOIN miembros_grupo acceso
              ON acceso.grupo_id = m.grupo_id AND acceso.usuario_id = m.remitente_id
            WHERE m.id = ? AND m.remitente_id = ?
            """, id, remitente) == 1;
    }
}
