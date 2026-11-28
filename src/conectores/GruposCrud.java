package conectores;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import protocolo.Protocolo.Fila;

/** Filas de grupos. DatosChat coordina las operaciones con miembros e invitaciones. */
public final class GruposCrud {
    public int crear(Connection c, int creador, String nombre, String descripcion) throws SQLException {
        return Sql.insertar(c, """
            INSERT INTO grupos(nombre, descripcion, creado_por) VALUES (?, ?, ?)
            """, nombre, descripcion, creador);
    }

    public Fila consultar(Connection c, int id) throws SQLException {
        return Sql.filas(c, "SELECT id, nombre, descripcion FROM grupos WHERE id = ?", id)
                .stream().findFirst().orElse(null);
    }

    public List<Fila> listar(Connection c, int usuario) throws SQLException {
        return Sql.filas(c, """
            SELECT g.id, g.nombre, g.descripcion
            FROM grupos g JOIN miembros_grupo m ON m.grupo_id = g.id
            WHERE m.usuario_id = ? ORDER BY g.nombre, g.id LIMIT 500
            """, usuario);
    }

    public boolean actualizar(Connection c, int id, String nombre, String descripcion) throws SQLException {
        return Sql.cambiar(c, "UPDATE grupos SET nombre = ?, descripcion = ? WHERE id = ?",
                nombre, descripcion, id) == 1;
    }

    public boolean eliminar(Connection c, int id) throws SQLException {
        return Sql.cambiar(c, "DELETE FROM grupos WHERE id = ?", id) == 1;
    }

    boolean bloquear(Connection c, int id) throws SQLException {
        return Sql.existe(c, "SELECT id FROM grupos WHERE id = ? FOR UPDATE", id);
    }

    int contarIntegrantes(Connection c, int grupo) throws SQLException {
        // UNION elimina IDs repetidos y solo toma invitaciones aún pendientes.
        return Sql.consultar(c, """
            SELECT COUNT(*) FROM (
                SELECT usuario_id AS usuario FROM miembros_grupo WHERE grupo_id = ?
                UNION
                SELECT invitado_id AS usuario FROM invitaciones_grupo WHERE grupo_id = ?
            ) AS integrantes
            """, r -> r.getInt(1), grupo, grupo).get(0);
    }
}
