package conectores;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import protocolo.Protocolo.Fila;

/** Las filas de esta tabla representan invitaciones pendientes. */
public final class InvitacionesGrupoCrud {
    public record Invitacion(int id, int grupo, int invitado, int autor) {}

    public int crear(Connection c, int grupo, int invitado, int autor) throws SQLException {
        return Sql.insertar(c, """
            INSERT INTO invitaciones_grupo(grupo_id, invitado_id, invitado_por_id) VALUES (?, ?, ?)
            """, grupo, invitado, autor);
    }

    public Invitacion consultar(Connection c, int grupo, int invitado) throws SQLException {
        return Sql.consultar(c, """
            SELECT id, grupo_id, invitado_id, invitado_por_id
            FROM invitaciones_grupo WHERE grupo_id = ? AND invitado_id = ?
            """, r -> new Invitacion(r.getInt(1), r.getInt(2), r.getInt(3), r.getInt(4)), grupo, invitado)
                .stream().findFirst().orElse(null);
    }

    public List<Fila> listar(Connection c, int invitado) throws SQLException {
        // El ID enviado al cliente es el del grupo, que se usa para responder.
        return Sql.filas(c, """
            SELECT g.id, g.nombre, CONCAT_WS(' ', u.nombre, u.apellidos)
            FROM invitaciones_grupo i JOIN grupos g ON g.id = i.grupo_id
            JOIN usuarios u ON u.id = i.invitado_por_id
            WHERE i.invitado_id = ? ORDER BY i.invitado_en DESC, i.id DESC LIMIT 500
            """, invitado);
    }

    public boolean actualizar(Connection c, int id, int autor) throws SQLException {
        return Sql.cambiar(c, "UPDATE invitaciones_grupo SET invitado_por_id = ? WHERE id = ?",
                autor, id) == 1;
    }

    public boolean eliminar(Connection c, int grupo, int invitado) throws SQLException {
        return Sql.cambiar(c, "DELETE FROM invitaciones_grupo WHERE grupo_id = ? AND invitado_id = ?",
                grupo, invitado) == 1;
    }
}
