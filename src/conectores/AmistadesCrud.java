package conectores;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import protocolo.Protocolo.Fila;

/** Una sola fila cubre las dos direcciones de una amistad. */
public final class AmistadesCrud {
    public record Amistad(int id, int solicitante, int destinatario, String estado) {}

    public int crear(Connection c, int origen, int destino) throws SQLException {
        return Sql.insertar(c, """
            INSERT INTO amistades(solicitante_id, destinatario_id) VALUES (?, ?)
            """, origen, destino);
    }

    public Amistad consultar(Connection c, int id) throws SQLException {
        return Sql.consultar(c, "SELECT id, solicitante_id, destinatario_id, estado FROM amistades WHERE id = ?",
                r -> new Amistad(r.getInt(1), r.getInt(2), r.getInt(3), r.getString(4)), id)
                .stream().findFirst().orElse(null);
    }

    public boolean aceptar(Connection c, int receptor, int origen) throws SQLException {
        return Sql.cambiar(c, """
            UPDATE amistades SET estado = 'ACEPTADA', aceptada_en = CURRENT_TIMESTAMP
            WHERE destinatario_id = ? AND solicitante_id = ? AND estado = 'PENDIENTE'
            """, receptor, origen) == 1;
    }

    public boolean rechazar(Connection c, int receptor, int origen) throws SQLException {
        return Sql.cambiar(c, """
            DELETE FROM amistades WHERE destinatario_id = ? AND solicitante_id = ?
            AND estado = 'PENDIENTE'
            """, receptor, origen) == 1;
    }

    public boolean eliminar(Connection c, int usuario, int otro) throws SQLException {
        return Sql.cambiar(c, """
            DELETE FROM amistades WHERE estado = 'ACEPTADA' AND menor_id = ? AND mayor_id = ?
            """, Math.min(usuario, otro), Math.max(usuario, otro)) == 1;
    }

    public List<Fila> amigos(Connection c, int usuario) throws SQLException {
        return Sql.filas(c, """
            SELECT u.id, CONCAT_WS(' ', u.nombre, u.apellidos), u.correo
            FROM amistades a JOIN usuarios u
                ON u.id = CASE WHEN a.solicitante_id = ? THEN a.destinatario_id ELSE a.solicitante_id END
            WHERE (a.solicitante_id = ? OR a.destinatario_id = ?) AND a.estado = 'ACEPTADA'
            ORDER BY u.nombre, u.apellidos, u.id LIMIT 500
            """, usuario, usuario, usuario);
    }

    public List<Fila> pendientes(Connection c, int usuario) throws SQLException {
        return Sql.filas(c, """
            SELECT u.id, CONCAT_WS(' ', u.nombre, u.apellidos), u.correo
            FROM amistades a JOIN usuarios u ON u.id = a.solicitante_id
            WHERE a.destinatario_id = ? AND a.estado = 'PENDIENTE'
            ORDER BY u.nombre, u.apellidos, u.id LIMIT 500
            """, usuario);
    }

    List<Integer> relacionados(Connection c, int usuario) throws SQLException {
        return Sql.consultar(c, """
            SELECT destinatario_id FROM amistades WHERE solicitante_id = ?
            UNION
            SELECT solicitante_id FROM amistades WHERE destinatario_id = ?
            """, r -> r.getInt(1), usuario, usuario);
    }
}
