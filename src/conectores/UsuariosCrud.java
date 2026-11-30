package conectores;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import protocolo.Protocolo.Fila;

/** CRUD de usuarios. Los campos visibles viajan como Fila y el hash queda en el servidor. */
public final class UsuariosCrud {
    record Credencial(Fila usuario, String hash) {}
    record CuentaRecuperacion(int id, String hash) {}

    CuentaRecuperacion paraRecuperar(Connection c, String correo, String nombre, String apellidos)
            throws SQLException {
        return Sql.consultar(c, """
            SELECT id, password_hash FROM usuarios
            WHERE correo = ? AND nombre = ? AND apellidos = ?
            """, r -> new CuentaRecuperacion(r.getInt(1), r.getString(2)), correo, nombre, apellidos)
                .stream().findFirst().orElse(null);
    }

    public int crear(Connection c, String nombre, String apellidos, String correo, String hash)
            throws SQLException {
        return Sql.insertar(c, """
            INSERT INTO usuarios(nombre, apellidos, correo, password_hash) VALUES (?, ?, ?, ?)
            """, nombre, apellidos, correo, hash);
    }

    public Fila consultar(Connection c, int id) throws SQLException {
        return Sql.filas(c, """
            SELECT id, CONCAT_WS(' ', nombre, apellidos), correo FROM usuarios WHERE id = ?
            """, id).stream().findFirst().orElse(null);
    }

    Credencial porCorreo(Connection c, String correo) throws SQLException {
        return Sql.consultar(c, """
            SELECT id, CONCAT_WS(' ', nombre, apellidos), correo, password_hash
            FROM usuarios WHERE correo = ?
            """, r -> new Credencial(new Fila(r.getInt(1), r.getString(2), r.getString(3)),
                r.getString(4)), correo).stream().findFirst().orElse(null);
    }

    public List<Fila> buscar(Connection c, int usuario, String texto) throws SQLException {
        String patron = "%" + texto + "%";
        return Sql.filas(c, """
            SELECT id, CONCAT_WS(' ', nombre, apellidos), correo FROM usuarios WHERE id <> ?
            AND (CONCAT_WS(' ', nombre, apellidos) LIKE ? OR correo LIKE ?)
            ORDER BY nombre, apellidos, id LIMIT 100
            """, usuario, patron, patron);
    }

    public boolean actualizar(Connection c, int id, String nombre, String apellidos, String correo)
            throws SQLException {
        return Sql.cambiar(c, "UPDATE usuarios SET nombre = ?, apellidos = ?, correo = ? WHERE id = ?",
                nombre, apellidos, correo, id) == 1;
    }

    String hash(Connection c, int id) throws SQLException {
        return Sql.consultar(c, "SELECT password_hash FROM usuarios WHERE id = ?",
                r -> r.getString(1), id).stream().findFirst().orElse(null);
    }

    boolean actualizarClave(Connection c, int id, String anterior, String nuevo) throws SQLException {
        return Sql.cambiar(c, "UPDATE usuarios SET password_hash = ? WHERE id = ? "
                + "AND BINARY password_hash = BINARY ?", nuevo, id, anterior) == 1;
    }

    /** La baja de cuentas con membresías o invitaciones requiere un flujo de grupos. */
    public boolean eliminar(Connection c, int id) throws SQLException {
        return Sql.cambiar(c, """
            DELETE FROM usuarios WHERE id = ?
            AND NOT EXISTS (SELECT 1 FROM miembros_grupo WHERE usuario_id = ?)
            AND NOT EXISTS (SELECT 1 FROM invitaciones_grupo WHERE invitado_id = ? OR invitado_por_id = ?)
            """, id, id, id, id) == 1;
    }
}
