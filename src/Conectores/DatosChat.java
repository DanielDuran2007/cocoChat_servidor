package conectores;

import protocolo.Protocolo.Fila;
import java.security.GeneralSecurityException;
import java.sql.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Aquí están las consultas de registro, amistades, grupos y mensajes.
 * El servidor llama a estos métodos después de identificar al cliente.
 * Los signos ? reciben valores por separado mediante PreparedStatement.
 */
public final class DatosChat {
    private final Base_Datos base;

    public DatosChat(Base_Datos base) {
        this.base = base;
    }

    public void registrar(String nombre, String apellido, String correo, String contrasena,
            String telefono, String genero)
            throws SQLException, GeneralSecurityException {
        String hash = Contrasenas.proteger(contrasena);
        try (Connection c = base.abrir()) {
            modificar(c, """
                INSERT INTO Usuarios(Nombre, Apellido, Email, Password, Telefono, Genero)
                VALUES (?, ?, ?, ?, ?, ?)
                """, nombre, apellido, correo, hash, telefono, genero);
        }
    }

    // null significa que el correo y la contraseña no identifican una cuenta.
    public Fila autenticar(String correo, String contrasena)
            throws SQLException, GeneralSecurityException {
        try (Connection c = base.abrir();
             PreparedStatement consulta = preparar(c, """
                 SELECT UsuarioID, CONCAT_WS(' ', Nombre, Apellido), Password
                 FROM Usuarios WHERE Email = ?
                 """, correo);
             ResultSet resultado = consulta.executeQuery()) {
            if (!resultado.next() || !Contrasenas.coincide(contrasena, resultado.getString(3))) {
                return null;
            }
            return new Fila(resultado.getInt(1), resultado.getString(2), correo);
        }
    }

    public boolean cambiarContrasena(Fila usuario, String actual, String nueva)
            throws SQLException, GeneralSecurityException {
        String hash = Contrasenas.proteger(nueva);
        try (Connection c = base.abrir();
             PreparedStatement consulta = preparar(c,
                     "SELECT Password FROM Usuarios WHERE UsuarioID = ?", usuario.id());
             ResultSet resultado = consulta.executeQuery()) {
            if (!resultado.next()) return false;
            String anterior = resultado.getString(1);
            if (!Contrasenas.coincide(actual, anterior)) return false;
            // La condición extra evita pisar otro cambio de contraseña simultáneo.
            return modificar(c, "UPDATE Usuarios SET Password = ? WHERE UsuarioID = ? "
                    + "AND BINARY Password = BINARY ?", hash, usuario.id(), anterior) == 1;
        }
    }

    public List<Fila> buscarUsuarios(int usuario, String nombre) throws SQLException {
        String patron = "%" + nombre + "%";
        return listar("""
            SELECT UsuarioID, CONCAT_WS(' ', Nombre, Apellido), Email
            FROM Usuarios WHERE UsuarioID <> ?
                AND (CONCAT_WS(' ', Nombre, Apellido) LIKE ? OR Email LIKE ?)
            ORDER BY Nombre, Apellido, UsuarioID LIMIT 100
            """, usuario, patron, patron);
    }

    public List<Fila> amigos(int usuario) throws SQLException {
        return listar("""
            SELECT u.UsuarioID, CONCAT_WS(' ', u.Nombre, u.Apellido), u.Email
            FROM Contactos c JOIN Usuarios u
                ON u.UsuarioID = CASE WHEN c.UsuarioID = ? THEN c.ContactoUsuarioID ELSE c.UsuarioID END
            WHERE (c.UsuarioID = ? OR c.ContactoUsuarioID = ?) AND c.Estado = 'amigo'
            ORDER BY u.Nombre, u.Apellido LIMIT 500
            """, usuario, usuario, usuario);
    }

    public List<Fila> solicitudes(int usuario) throws SQLException {
        return listar("""
            SELECT u.UsuarioID, CONCAT_WS(' ', u.Nombre, u.Apellido), u.Email
            FROM Contactos c JOIN Usuarios u ON u.UsuarioID = c.UsuarioID
            WHERE c.ContactoUsuarioID = ? AND c.Estado = 'pendiente'
            ORDER BY u.Nombre, u.Apellido LIMIT 500
            """, usuario);
    }

    public boolean solicitar(int remitente, int destino) throws SQLException {
        if (remitente == destino) return false;
        try (Connection c = base.abrir()) {
            // La restricción única cubre duplicados en ambos sentidos.
            return modificar(c, """
                INSERT INTO Contactos(UsuarioID, ContactoUsuarioID, Estado)
                VALUES (?, ?, 'pendiente')
                """, remitente, destino) == 1;
        } catch (SQLIntegrityConstraintViolationException restriccion) {
            if (restriccion.getErrorCode() == 1062 || restriccion.getErrorCode() == 1452) return false;
            throw restriccion;
        }
    }

    public boolean responderSolicitud(int receptor, int remitente, boolean aceptar) throws SQLException {
        String sql = aceptar
                ? "UPDATE Contactos SET Estado = 'amigo' WHERE UsuarioID = ? AND ContactoUsuarioID = ? AND Estado = 'pendiente'"
                : "DELETE FROM Contactos WHERE UsuarioID = ? AND ContactoUsuarioID = ? AND Estado = 'pendiente'";
        try (Connection c = base.abrir()) {
            return modificar(c, sql, remitente, receptor) == 1;
        }
    }

    public boolean eliminarAmigo(int usuario, int amigo) throws SQLException {
        try (Connection c = base.abrir()) {
            return modificar(c, """
                DELETE FROM Contactos WHERE Estado = 'amigo'
                AND MenorID = LEAST(?, ?) AND MayorID = GREATEST(?, ?)
                """, usuario, amigo, usuario, amigo) == 1;
        }
    }

    public List<Fila> grupos(int usuario) throws SQLException {
        // Global aparece para todos. Los demás se muestran solo a sus miembros.
        return listar("""
            SELECT g.GrupoID, g.Nombre, g.Descripcion
            FROM Grupos g LEFT JOIN MiembrosGrupo m ON g.GrupoID = m.GrupoID AND m.UsuarioID = ?
            WHERE g.EsGlobal OR m.UsuarioID IS NOT NULL
            ORDER BY g.EsGlobal DESC, g.Nombre, g.GrupoID LIMIT 500
            """, usuario);
    }

    public void crearGrupo(int usuario, String nombre, String descripcion) throws SQLException {
        try (Connection c = base.abrir()) {
            // Una transacción hace que el grupo y su administrador se guarden juntos.
            c.setAutoCommit(false);
            try (PreparedStatement consulta = c.prepareStatement(
                    "INSERT INTO Grupos(Nombre, Descripcion) VALUES (?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                consulta.setString(1, nombre);
                consulta.setString(2, descripcion);
                consulta.executeUpdate();
                try (ResultSet llaves = consulta.getGeneratedKeys()) {
                    if (!llaves.next()) throw new SQLException("No se obtuvo el ID del grupo.");
                    modificar(c, """
                        INSERT INTO MiembrosGrupo(GrupoID, UsuarioID, EsAdministrador) VALUES (?, ?, TRUE)
                        """, llaves.getInt(1), usuario);
                }
                c.commit();
            } catch (SQLException error) {
                c.rollback();
                throw error;
            }
        }
    }

    public boolean agregarMiembro(int administrador, int grupo, int nuevo) throws SQLException {
        try (Connection c = base.abrir()) {
            // La misma consulta comprueba el rol y que el nuevo miembro sea amigo.
            return modificar(c, """
                INSERT INTO MiembrosGrupo(GrupoID, UsuarioID)
                SELECT m.GrupoID, ?
                FROM MiembrosGrupo m JOIN Contactos a
                ON a.MenorID = LEAST(?, ?) AND a.MayorID = GREATEST(?, ?)
                WHERE m.GrupoID = ? AND m.UsuarioID = ? AND m.EsAdministrador AND a.Estado = 'amigo'
                """, nuevo, administrador, nuevo, administrador, nuevo, grupo, administrador) == 1;
        } catch (SQLIntegrityConstraintViolationException restriccion) {
            if (restriccion.getErrorCode() == 1062) return false;
            throw restriccion;
        }
    }

    public List<Fila> miembros(int usuario, int grupo) throws SQLException {
        return listar("""
            SELECT u.UsuarioID, CONCAT_WS(' ', u.Nombre, u.Apellido),
                CASE WHEN m.EsAdministrador THEN 'Administrador' ELSE 'Miembro' END
            FROM Grupos g LEFT JOIN MiembrosGrupo m ON m.GrupoID = g.GrupoID
            JOIN Usuarios u ON g.EsGlobal OR u.UsuarioID = m.UsuarioID
            WHERE g.GrupoID = ? AND (g.EsGlobal OR EXISTS (
                SELECT 1 FROM MiembrosGrupo propio WHERE propio.GrupoID = g.GrupoID AND propio.UsuarioID = ?))
            ORDER BY u.Nombre, u.Apellido LIMIT 500
            """, grupo, usuario);
    }

    public boolean salirGrupo(int usuario, int grupo) throws SQLException {
        try (Connection c = base.abrir()) {
            return modificar(c, """
                DELETE FROM MiembrosGrupo WHERE GrupoID = ? AND UsuarioID = ? AND NOT EsAdministrador
                """, grupo, usuario) == 1;
        }
    }

    public boolean eliminarGrupo(int usuario, int grupo) throws SQLException {
        try (Connection c = base.abrir()) {
            // MySQL elimina miembros y mensajes del grupo por ON DELETE CASCADE.
            return modificar(c, """
                DELETE FROM Grupos WHERE GrupoID = ? AND NOT EsGlobal AND EXISTS (
                    SELECT 1 FROM MiembrosGrupo WHERE GrupoID = ? AND UsuarioID = ? AND EsAdministrador)
                """, grupo, grupo, usuario) == 1;
        }
    }

    public boolean enviarPrivado(int remitente, int destino, String texto) throws SQLException {
        if (remitente == destino) return false;
        try (Connection c = base.abrir()) {
            return modificar(c, """
                INSERT INTO MensajesIndividuales(RemitenteID, DestinatarioID, Contenido)
                SELECT ?, UsuarioID, ? FROM Usuarios WHERE UsuarioID = ?
                """, remitente, texto, destino) == 1;
        }
    }

    public boolean enviarGrupo(int remitente, int grupo, String texto) throws SQLException {
        try (Connection c = base.abrir()) {
            return modificar(c, """
                INSERT INTO MensajesGrupo(GrupoID, RemitenteID, Contenido)
                SELECT g.GrupoID, ?, ? FROM Grupos g
                WHERE g.GrupoID = ? AND (g.EsGlobal OR EXISTS (
                    SELECT 1 FROM MiembrosGrupo m WHERE m.GrupoID = g.GrupoID AND m.UsuarioID = ?))
                """, remitente, texto, grupo, remitente) == 1;
        }
    }

    public List<Fila> historialPrivado(int usuario, int otraPersona) throws SQLException {
        List<Fila> historial = listar("""
            SELECT m.MensajeID, CONCAT_WS(' ', u.Nombre, u.Apellido),
                CONCAT(m.FechaEnvio, ' | ', m.Contenido)
            FROM MensajesIndividuales m JOIN Usuarios u ON u.UsuarioID = m.RemitenteID
            WHERE (m.RemitenteID = ? AND m.DestinatarioID = ?)
                OR (m.RemitenteID = ? AND m.DestinatarioID = ?)
            ORDER BY m.MensajeID DESC LIMIT 200
            """, usuario, otraPersona, otraPersona, usuario);
        // MySQL toma primero los 200 más recientes. La ventana los lee de antiguo a nuevo.
        Collections.reverse(historial);
        return historial;
    }

    public List<Fila> historialGrupo(int usuario, int grupo) throws SQLException {
        List<Fila> historial = listar("""
            SELECT m.MensajeID, CONCAT_WS(' ', u.Nombre, u.Apellido),
                CONCAT(m.FechaEnvio, ' | ', m.Contenido)
            FROM MensajesGrupo m JOIN Usuarios u ON u.UsuarioID = m.RemitenteID
            JOIN Grupos g ON g.GrupoID = m.GrupoID
            WHERE g.GrupoID = ? AND (g.EsGlobal OR EXISTS (
                SELECT 1 FROM MiembrosGrupo mg WHERE mg.GrupoID = g.GrupoID AND mg.UsuarioID = ?))
            ORDER BY m.MensajeID DESC LIMIT 200
            """, grupo, usuario);
        Collections.reverse(historial);
        return historial;
    }

    private List<Fila> listar(String sql, Object... valores) throws SQLException {
        // try-with-resources cierra la conexión, la consulta y el resultado al salir.
        try (Connection c = base.abrir();
             PreparedStatement consulta = preparar(c, sql, valores);
             ResultSet resultado = consulta.executeQuery()) {
            List<Fila> filas = new ArrayList<>();
            while (resultado.next()) {
                filas.add(new Fila(resultado.getInt(1), resultado.getString(2), resultado.getString(3)));
            }
            return filas;
        }
    }

    private int modificar(Connection c, String sql, Object... valores) throws SQLException {
        try (PreparedStatement consulta = preparar(c, sql, valores)) {
            return consulta.executeUpdate();
        }
    }

    private PreparedStatement preparar(Connection c, String sql, Object... valores) throws SQLException {
        PreparedStatement consulta = c.prepareStatement(sql);
        try {
            for (int i = 0; i < valores.length; i++) consulta.setObject(i + 1, valores[i]);
            return consulta;
        } catch (SQLException error) {
            consulta.close();
            throw error;
        }
    }
}
