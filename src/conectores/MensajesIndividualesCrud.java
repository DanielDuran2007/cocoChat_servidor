package conectores;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import protocolo.Protocolo.Fila;

/** CRUD de mensajes privados. Consultar requiere ser parte de la conversación. */
public final class MensajesIndividualesCrud {
    private static final String VISTA = """
        SELECT m.id, CONCAT_WS(' ', u.nombre, u.apellidos),
            CONCAT(m.remitente_id, ' | ', m.enviado_en, ' | ', m.contenido)
        FROM mensajes_individuales m JOIN usuarios u ON u.id = m.remitente_id
        """;

    public boolean crear(Connection c, int remitente, int destinatario, String contenido)
            throws SQLException {
        if (remitente == destinatario) return false;
        return Sql.cambiar(c, """
            INSERT INTO mensajes_individuales(remitente_id, destinatario_id, contenido)
            SELECT ?, id, ? FROM usuarios WHERE id = ?
            """, remitente, contenido, destinatario) == 1;
    }

    public Fila consultar(Connection c, int id, int usuario) throws SQLException {
        return Sql.filas(c, VISTA + "WHERE m.id = ? AND (m.remitente_id = ? OR m.destinatario_id = ?)",
                id, usuario, usuario).stream().findFirst().orElse(null);
    }

    public List<Fila> historial(Connection c, int usuario, int otro) throws SQLException {
        List<Fila> filas = Sql.filas(c, VISTA + """
            WHERE (m.remitente_id = ? AND m.destinatario_id = ?)
               OR (m.remitente_id = ? AND m.destinatario_id = ?)
            ORDER BY m.enviado_en DESC, m.id DESC LIMIT 200
            """, usuario, otro, otro, usuario);
        Collections.reverse(filas);
        return filas;
    }

    public boolean actualizar(Connection c, int id, int remitente, String contenido) throws SQLException {
        return Sql.cambiar(c, """
            UPDATE mensajes_individuales SET contenido = ? WHERE id = ? AND remitente_id = ?
            """, contenido, id, remitente) == 1;
    }

    public boolean eliminar(Connection c, int id, int remitente) throws SQLException {
        return Sql.cambiar(c, "DELETE FROM mensajes_individuales WHERE id = ? AND remitente_id = ?",
                id, remitente) == 1;
    }
}
