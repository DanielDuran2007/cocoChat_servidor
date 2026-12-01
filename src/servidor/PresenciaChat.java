package servidor;

import conectores.DatosChat;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import protocolo.Protocolo;
import protocolo.Protocolo.Fila;

final class PresenciaChat {
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");
    private record Sesion(Fila usuario, int conexiones) {}
    private record Pareja(int primero, int segundo) {
        static Pareja de(int a, int b) {
            return new Pareja(Math.min(a, b), Math.max(a, b));
        }
    }

    private final Map<Integer, Sesion> conectados = new HashMap<>();
    private final Map<Pareja, ArrayDeque<Fila>> temporales = new HashMap<>();
    private int siguienteId = -1;

    synchronized void conectar(Fila usuario) {
        conectados.compute(usuario.id(), (id, anterior) ->
                new Sesion(usuario, anterior == null ? 1 : anterior.conexiones() + 1));
    }

    synchronized void desconectar(int id) {
        Sesion sesion = conectados.get(id);
        if (sesion == null) return;
        if (sesion.conexiones() > 1) {
            conectados.put(id, new Sesion(sesion.usuario(), sesion.conexiones() - 1));
            return;
        }
        conectados.remove(id);
    }

    synchronized boolean conectado(int id) {
        return conectados.containsKey(id);
    }

    synchronized List<Fila> listar(int excepto) {
        return conectados.values().stream().map(Sesion::usuario)
                .filter(fila -> fila.id() != excepto)
                .sorted(Comparator.comparing(Fila::titulo).thenComparingInt(Fila::id))
                .limit(Protocolo.MAX_FILAS).toList();
    }

    synchronized List<Fila> historialTemporal(int usuario, int otro) {
        var historial = temporales.get(Pareja.de(usuario, otro));
        return historial == null ? List.of() : List.copyOf(historial);
    }

    synchronized void salirDelChat(int usuario, int otro) {
        temporales.remove(Pareja.de(usuario, otro));
    }

    synchronized boolean enviarTemporal(Fila autor, int destino, String texto, DatosChat datos) throws SQLException {
        Sesion receptor = conectados.get(destino);
        if (autor.id() == destino || receptor == null) return false;
        datos.registrarEnvioTemporal(autor, receptor.usuario(), texto);
        var historial = temporales.computeIfAbsent(Pareja.de(autor.id(), destino), p -> new ArrayDeque<>());
        if (historial.size() == 200) historial.removeFirst();
        String fecha = LocalDateTime.now(ZoneOffset.UTC).format(FECHA);
        historial.addLast(new Fila(siguienteId--, autor.titulo(),
                autor.id() + " | " + fecha + " | " + texto));
        return true;
    }
}
