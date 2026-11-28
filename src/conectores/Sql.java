package conectores;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import protocolo.Protocolo.Fila;

/** Operaciones JDBC comunes. La clase que abre la transacción cierra la conexión. */
final class Sql {
    private Sql() {}

    private static void parametros(PreparedStatement consulta, Object[] valores) throws SQLException {
        for (int i = 0; i < valores.length; i++) consulta.setObject(i + 1, valores[i]);
    }

    static int cambiar(Connection c, String sql, Object... valores) throws SQLException {
        try (var consulta = c.prepareStatement(sql)) {
            parametros(consulta, valores);
            return consulta.executeUpdate();
        }
    }

    static int insertar(Connection c, String sql, Object... valores) throws SQLException {
        try (var consulta = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            parametros(consulta, valores);
            if (consulta.executeUpdate() != 1) throw new SQLException("No se creó la fila.");
            try (var llaves = consulta.getGeneratedKeys()) {
                if (llaves.next()) return llaves.getInt(1);
                throw new SQLException("No se obtuvo el identificador.");
            }
        }
    }

    @FunctionalInterface
    interface Leer<T> {
        T leer(ResultSet fila) throws SQLException;
    }

    static <T> List<T> consultar(Connection c, String sql, Leer<T> lector, Object... valores)
            throws SQLException {
        try (var consulta = c.prepareStatement(sql)) {
            parametros(consulta, valores);
            try (var resultado = consulta.executeQuery()) {
                List<T> datos = new ArrayList<>();
                while (resultado.next()) datos.add(lector.leer(resultado));
                return datos;
            }
        }
    }

    static List<Fila> filas(Connection c, String sql, Object... valores) throws SQLException {
        return consultar(c, sql, r -> new Fila(r.getInt(1), r.getString(2), r.getString(3)), valores);
    }

    static boolean existe(Connection c, String sql, Object... valores) throws SQLException {
        return !consultar(c, sql, r -> true, valores).isEmpty();
    }
}
