package conectores;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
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

    void crearEnvio(Connection c, int usuario, String accion) throws SQLException {
        int limite = 100;
        if (accion.codePointCount(0, accion.length()) <= limite) {
            crear(c, accion, usuario, "OK");
            return;
        }

        // Cada parte apunta a la cabecera. Sus IDs conservan el orden de escritura.
        int id = crear(c, "@MENSAJE", usuario, "OK");
        String prefijo = "@PARTE:" + id + ":";
        int capacidad = limite - prefijo.length();
        for (int inicio = 0; inicio < accion.length();) {
            int caracteres = Math.min(capacidad, accion.codePointCount(inicio, accion.length()));
            int fin = accion.offsetByCodePoints(inicio, caracteres);
            crear(c, prefijo + accion.substring(inicio, fin), usuario, "ERROR");
            inicio = fin;
        }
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

    private record AccionVisor(int id, String fecha, StringBuilder texto) {}

    List<Fila> listarActividad(Connection c) throws SQLException {
        var acciones = new LinkedHashMap<Integer, AccionVisor>();
        Sql.consultar(c, """
            SELECT v.id, v.accion, CONCAT_WS(' ', u.nombre, u.apellidos), v.resultado, v.ocurrido_en,
                   SUBSTRING(p.accion, CHAR_LENGTH(CONCAT('@PARTE:', v.id, ':')) + 1)
            FROM (SELECT id, accion, usuario_id, resultado, ocurrido_en FROM visor
                  WHERE NOT (resultado = 'ERROR' AND accion LIKE '@PARTE:%')
                  ORDER BY ocurrido_en DESC, id DESC LIMIT 500) v
            LEFT JOIN usuarios u ON u.id = v.usuario_id
            LEFT JOIN visor p ON v.accion = '@MENSAJE'
                AND p.resultado = 'ERROR' AND p.accion LIKE CONCAT('@PARTE:', v.id, ':%')
            ORDER BY v.ocurrido_en, v.id, p.id
            """, r -> {
                int id = r.getInt(1);
                AccionVisor accion = acciones.get(id);
                if (accion == null) {
                    String evento = r.getString(2);
                    String usuario = r.getString(3);
                    String texto = evento.equals("@MENSAJE") ? ""
                            : evento.contains(" envió \"") ? evento
                            : (usuario.isBlank() ? "" : usuario + " · ")
                                    + evento.replace('_', ' ') + " · " + r.getString(4);
                    accion = new AccionVisor(id, r.getObject(5, LocalDateTime.class).format(FECHA) + " UTC",
                            new StringBuilder(texto));
                    acciones.put(id, accion);
                }
                String parte = r.getString(6);
                if (parte != null) accion.texto().append(parte);
                return accion;
            });
        return acciones.values().stream()
                .map(accion -> new Fila(accion.id(), accion.texto().toString(), accion.fecha()))
                .toList();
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
