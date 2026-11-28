package conectores;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import protocolo.Protocolo.Fila;

/** La clave de una membresía es la pareja (grupo, usuario). */
public final class MiembrosGrupoCrud {
    public boolean crear(Connection c, int grupo, int usuario, boolean admin) throws SQLException {
        return Sql.cambiar(c, "INSERT INTO miembros_grupo(grupo_id, usuario_id, rol) VALUES (?, ?, ?)",
                grupo, usuario, admin ? "admin" : "miembro") == 1;
    }

    public String consultar(Connection c, int grupo, int usuario) throws SQLException {
        return Sql.consultar(c, "SELECT rol FROM miembros_grupo WHERE grupo_id = ? AND usuario_id = ?",
                r -> r.getString(1), grupo, usuario).stream().findFirst().orElse(null);
    }

    public List<Fila> listar(Connection c, int grupo, int solicitante) throws SQLException {
        return Sql.filas(c, """
            SELECT u.id, CONCAT_WS(' ', u.nombre, u.apellidos),
                CASE WHEN m.rol = 'admin' THEN 'Administrador' ELSE 'Miembro' END
            FROM miembros_grupo m JOIN usuarios u ON u.id = m.usuario_id
            WHERE m.grupo_id = ? AND EXISTS (
                SELECT 1 FROM miembros_grupo propio WHERE propio.grupo_id = m.grupo_id AND propio.usuario_id = ?)
            ORDER BY u.nombre, u.apellidos, u.id LIMIT 500
            """, grupo, solicitante);
    }

    public boolean actualizar(Connection c, int grupo, int usuario, boolean admin) throws SQLException {
        return Sql.cambiar(c, "UPDATE miembros_grupo SET rol = ? WHERE grupo_id = ? AND usuario_id = ?",
                admin ? "admin" : "miembro", grupo, usuario) == 1;
    }

    public boolean eliminar(Connection c, int grupo, int usuario) throws SQLException {
        return Sql.cambiar(c, "DELETE FROM miembros_grupo WHERE grupo_id = ? AND usuario_id = ?",
                grupo, usuario) == 1;
    }
}
