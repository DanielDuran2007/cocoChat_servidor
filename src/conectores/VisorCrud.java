package conectores;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

/** Registro de eventos. Actualizar o eliminar queda reservado al mantenimiento interno. */
public final class VisorCrud {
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
