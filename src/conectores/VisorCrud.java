package conectores;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import protocolo.Protocolo.Fila;

/** Registro de eventos. Actualizar o eliminar queda reservado al mantenimiento interno. */
public final class VisorCrud {
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");
    public record Evento(int id, String accion, Integer usuario, String resultado, LocalDateTime fecha) {}

    public int crear(Connection c, String accion, Integer usuario, String resultado) throws SQLException {
        return Sql.insertar(c, "INSERT INTO visor(accion, usuario_id, resultado) VALUES (?, ?, ?)",
                accion, usuario, resultado);
    }

    public Evento consultar(Connection c, int id) throws SQLException {
        return Sql.consultar(c, """
            SELECT id, accion, usuario_id, resultado, ocurrido_en FROM visor WHERE id = ?
            """, this::evento, id).stream().findFirst().orElse(null);
    }

    public List<Evento> listar(Connection c) throws SQLException {
        return Sql.consultar(c, """
            SELECT id, accion, usuario_id, resultado, ocurrido_en FROM visor
            ORDER BY ocurrido_en DESC, id DESC LIMIT 500
            """, this::evento);
    }

    List<Fila> listarActividad(Connection c) throws SQLException {
        return Sql.consultar(c, """
            SELECT v.id, v.accion, CONCAT_WS(' ', u.nombre, u.apellidos), v.resultado, v.ocurrido_en
            FROM (SELECT id, accion, usuario_id, resultado, ocurrido_en FROM visor
                  ORDER BY ocurrido_en DESC, id DESC LIMIT 500) v
            LEFT JOIN usuarios u ON u.id = v.usuario_id
            ORDER BY v.ocurrido_en, v.id
            """, r -> {
                String usuario = r.getString(3);
                String descripcion = (usuario.isBlank() ? "" : usuario + " · ")
                        + r.getString(2).replace('_', ' ') + " · " + r.getString(4);
                return new Fila(r.getInt(1), descripcion,
                        r.getObject(5, LocalDateTime.class).format(FECHA) + " UTC");
            });
    }

    private Evento evento(java.sql.ResultSet r) throws SQLException {
        return new Evento(r.getInt(1), r.getString(2), r.getObject(3, Integer.class),
                r.getString(4), r.getTimestamp(5).toLocalDateTime());
    }

    public boolean actualizar(Connection c, int id, String resultado) throws SQLException {
        return Sql.cambiar(c, "UPDATE visor SET resultado = ? WHERE id = ?", resultado, id) == 1;
    }

    public boolean eliminar(Connection c, int id) throws SQLException {
        return Sql.cambiar(c, "DELETE FROM visor WHERE id = ?", id) == 1;
    }
}
