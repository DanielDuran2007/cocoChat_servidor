package conectores;

import java.security.GeneralSecurityException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.LinkedHashSet;
import java.util.List;
import protocolo.Protocolo.Fila;

/**
 * Aplica las reglas del chat. AtenderCliente valida el formato de la petición y
 * toma el usuario de la sesión. Los CRUD ejecutan SQL en la conexión recibida.
 */
public final class DatosChat {
    private final Base_Datos base;
    private final UsuariosCrud usuarios = new UsuariosCrud();
    private final AmistadesCrud amistades = new AmistadesCrud();
    private final GruposCrud grupos = new GruposCrud();
    private final MiembrosGrupoCrud miembros = new MiembrosGrupoCrud();
    private final InvitacionesGrupoCrud invitaciones = new InvitacionesGrupoCrud();
    private final MensajesIndividualesCrud privados = new MensajesIndividualesCrud();
    private final MensajesGrupoCrud grupales = new MensajesGrupoCrud();
    private final VisorCrud visor = new VisorCrud();

    public DatosChat(Base_Datos base) {
        this.base = base;
    }

    public void registrar(String nombre, String apellidos, String correo, String contrasena)
            throws SQLException, GeneralSecurityException {
        String hash = Contrasenas.proteger(contrasena);
        transaccion(c -> {
            int id = usuarios.crear(c, nombre, apellidos, correo, hash);
            visor.crear(c, "REGISTRO", id, "OK");
            return id;
        });
    }

    public Fila autenticar(String correo, String contrasena)
            throws SQLException, GeneralSecurityException {
        try (var c = base.abrir()) {
            var credencial = usuarios.porCorreo(c, correo);
            if (credencial == null || !Contrasenas.coincide(contrasena, credencial.hash())) {
                visor.crear(c, "LOGIN", null, "RECHAZADO");
                return null;
            }
            visor.crear(c, "LOGIN", credencial.usuario().id(), "OK");
            return credencial.usuario();
        }
    }

    public void registrarCierre(int usuario) throws SQLException {
        try (var c = base.abrir()) {
            visor.crear(c, "CIERRE_SESION", usuario, "OK");
        }
    }

    public boolean cambiarContrasena(Fila usuario, String actual, String nueva)
            throws SQLException, GeneralSecurityException {
        String anterior;
        try (var c = base.abrir()) {
            anterior = usuarios.hash(c, usuario.id());
        }
        if (anterior == null || !Contrasenas.coincide(actual, anterior)) return false;
        String hash = Contrasenas.proteger(nueva);
        return conEvento(usuario.id(), "CAMBIAR_CLAVE",
                c -> usuarios.actualizarClave(c, usuario.id(), anterior, hash));
    }

    public boolean verificarRecuperacion(String correo, String nombre, String apellidos)
            throws SQLException {
        try (var c = base.abrir()) {
            return usuarios.paraRecuperar(c, correo, nombre, apellidos) != null;
        }
    }

    public boolean recuperarContrasena(String correo, String nombre, String apellidos, String nueva)
            throws SQLException, GeneralSecurityException {
        UsuariosCrud.CuentaRecuperacion cuenta;
        try (var c = base.abrir()) {
            cuenta = usuarios.paraRecuperar(c, correo, nombre, apellidos);
        }
        if (cuenta == null) return false;

        String hash = Contrasenas.proteger(nueva);
        return conEvento(cuenta.id(), "RECUPERAR_CLAVE",
                c -> usuarios.actualizarClave(c, cuenta.id(), cuenta.hash(), hash));
    }

    public List<Fila> buscarUsuarios(int usuario, String texto) throws SQLException {
        try (var c = base.abrir()) { return usuarios.buscar(c, usuario, texto); }
    }

    public List<Fila> amigos(int usuario) throws SQLException {
        try (var c = base.abrir()) { return amistades.amigos(c, usuario); }
    }

    public List<Fila> solicitudes(int usuario) throws SQLException {
        try (var c = base.abrir()) { return amistades.pendientes(c, usuario); }
    }

    public List<Fila> candidatosAmistad(int usuario) throws SQLException {
        try (var c = base.abrir()) {
            return usuarios.candidatosAmistad(c, usuario);
        }
    }

    public List<Fila> usuariosRegistrados(int usuario) throws SQLException {
        try (var c = base.abrir()) { return usuarios.registrados(c, usuario); }
    }

    public Fila usuario(int id) throws SQLException {
        try (var c = base.abrir()) { return usuarios.consultar(c, id); }
    }

    public boolean sonAmigos(int usuario, int otro) throws SQLException {
        try (var c = base.abrir()) { return amistades.sonAmigos(c, usuario, otro); }
    }

    public List<Fila> actividad() throws SQLException {
        try (var c = base.abrir()) { return visor.listarActividad(c); }
    }

    public boolean solicitar(int remitente, int destino) throws SQLException {
        if (remitente == destino) return false;
        try {
            return conEvento(remitente, "SOLICITAR", c -> amistades.crear(c, remitente, destino) > 0);
        } catch (SQLIntegrityConstraintViolationException error) {
            if (error.getErrorCode() == 1062 || error.getErrorCode() == 1452) return false;
            throw error;
        }
    }

    public boolean responderSolicitud(int receptor, int remitente, boolean aceptar) throws SQLException {
        return conEvento(receptor, aceptar ? "ACEPTAR" : "RECHAZAR",
                c -> aceptar ? amistades.aceptar(c, receptor, remitente)
                             : amistades.rechazar(c, receptor, remitente));
    }

    public boolean eliminarAmigo(int usuario, int amigo) throws SQLException {
        return conEvento(usuario, "ELIMINAR_AMIGO", c -> amistades.eliminar(c, usuario, amigo));
    }

    public List<Fila> grupos(int usuario) throws SQLException {
        try (var c = base.abrir()) { return grupos.listar(c, usuario); }
    }

    public Fila crearGrupo(int usuario, String nombre, List<Integer> invitados)
            throws SQLException {
        var distintos = new LinkedHashSet<>(invitados);
        if (distintos.contains(usuario) || distintos.size() != invitados.size() || distintos.size() < 2) {
            throw new IllegalArgumentException("Invita al menos a dos usuarios distintos del administrador.");
        }

        return transaccion(c -> {
            int grupo = grupos.crear(c, usuario, nombre);
            miembros.crear(c, grupo, usuario, true);
            for (int invitado : distintos) invitaciones.crear(c, grupo, invitado, usuario);
            visor.crear(c, "CREAR_GRUPO", usuario, "OK");
            return grupos.consultar(c, grupo);
        });
    }

    public boolean invitarGrupo(int admin, int grupo, int invitado) throws SQLException {
        try {
            return conEvento(admin, "INVITAR_GRUPO", c -> {
                if (!grupos.bloquear(c, grupo) || !"admin".equals(miembros.consultar(c, grupo, admin))
                        || miembros.consultar(c, grupo, invitado) != null
                        || invitaciones.consultar(c, grupo, invitado) != null) return false;
                return invitaciones.crear(c, grupo, invitado, admin) > 0;
            });
        } catch (SQLIntegrityConstraintViolationException error) {
            if (error.getErrorCode() == 1062 || error.getErrorCode() == 1452) return false;
            throw error;
        }
    }

    public List<Fila> invitacionesGrupo(int usuario) throws SQLException {
        try (var c = base.abrir()) { return invitaciones.listar(c, usuario); }
    }

    public boolean responderInvitacion(int usuario, int grupo, boolean aceptar) throws SQLException {
        return conEvento(usuario, aceptar ? "ACEPTAR_INVITACION_GRUPO" : "RECHAZAR_INVITACION_GRUPO", c -> {
            // Todas las operaciones que cambian el conteo toman primero este bloqueo.
            if (!grupos.bloquear(c, grupo) || !invitaciones.eliminar(c, grupo, usuario)) return false;
            if (aceptar) {
                miembros.crear(c, grupo, usuario, false);
            } else {
                eliminarSiIncompleto(c, grupo, usuario);
            }
            return true;
        });
    }

    public boolean cancelarInvitacion(int admin, int grupo, int invitado) throws SQLException {
        return conEvento(admin, "CANCELAR_INVITACION_GRUPO", c -> {
            if (!grupos.bloquear(c, grupo) || !"admin".equals(miembros.consultar(c, grupo, admin))
                    || !invitaciones.eliminar(c, grupo, invitado)) return false;
            eliminarSiIncompleto(c, grupo, admin);
            return true;
        });
    }

    public List<Fila> miembros(int usuario, int grupo) throws SQLException {
        try (var c = base.abrir()) { return miembros.listar(c, grupo, usuario); }
    }

    public List<Fila> candidatosGrupo(int usuario, int grupo) throws SQLException {
        try (var c = base.abrir()) {
            if (!"admin".equals(miembros.consultar(c, grupo, usuario))) {
                throw new IllegalArgumentException("Solo el administrador puede invitar a un grupo.");
            }
            return usuarios.candidatosGrupo(c, grupo);
        }
    }

    public boolean salirGrupo(int usuario, int grupo) throws SQLException {
        return conEvento(usuario, "SALIR_GRUPO", c -> {
            if (!grupos.bloquear(c, grupo) || !"miembro".equals(miembros.consultar(c, grupo, usuario))
                    || !miembros.eliminar(c, grupo, usuario)) return false;
            eliminarSiIncompleto(c, grupo, usuario);
            return true;
        });
    }

    public boolean eliminarGrupo(int usuario, int grupo) throws SQLException {
        return conEvento(usuario, "ELIMINAR_GRUPO", c -> grupos.bloquear(c, grupo)
                && "admin".equals(miembros.consultar(c, grupo, usuario)) && grupos.eliminar(c, grupo));
    }

    private void eliminarSiIncompleto(Connection c, int grupo, int actor) throws SQLException {
        if (grupos.contarIntegrantes(c, grupo) < 3) {
            // Las claves en cascada borran los datos dependientes del grupo.
            grupos.eliminar(c, grupo);
            visor.crear(c, "GRUPO_ELIMINADO_POR_MINIMO", actor, "OK");
        }
    }

    public boolean enviarPrivado(Fila remitente, int destino, String texto) throws SQLException {
        return conResultado(remitente.id(), false, "ENVIAR_PRIVADO", c -> {
            Fila destinatario = usuarios.consultar(c, destino);
            if (destinatario == null || !amistades.sonAmigos(c, remitente.id(), destino)
                    || !privados.crear(c, remitente.id(), destino, texto)) return false;
            guardarEnvio(c, remitente, texto, " a " + destinatario.titulo());
            return true;
        });
    }

    public boolean enviarGrupo(Fila remitente, int grupo, String texto) throws SQLException {
        return conResultado(remitente.id(), false, "ENVIAR_GRUPO", c -> {
            if (!grupos.bloquear(c, grupo) || !grupales.crear(c, grupo, remitente.id(), texto)) return false;
            guardarEnvio(c, remitente, texto, " en el grupo \"" + grupos.consultar(c, grupo).titulo() + "\"");
            return true;
        });
    }

    public void registrarEnvioTemporal(Fila remitente, Fila destino, String texto) throws SQLException {
        transaccion(c -> {
            guardarEnvio(c, remitente, texto, " a " + destino.titulo());
            return null;
        });
    }

    private void guardarEnvio(Connection c, Fila remitente, String texto, String destino) throws SQLException {
        visor.crearEnvio(c, remitente.id(), remitente.titulo() + " envió \"" + texto + "\"" + destino);
    }

    public List<Fila> historialPrivado(int usuario, int otraPersona) throws SQLException {
        try (var c = base.abrir()) { return privados.historial(c, usuario, otraPersona); }
    }

    public List<Fila> historialGrupo(int usuario, int grupo) throws SQLException {
        try (var c = base.abrir()) { return grupales.historial(c, grupo, usuario); }
    }

    @FunctionalInterface
    private interface Operacion<T> {
        T ejecutar(Connection c) throws SQLException;
    }

    private boolean conEvento(int usuario, String accion, Operacion<Boolean> operacion)
            throws SQLException {
        return conResultado(usuario, true, accion, operacion);
    }

    private boolean conResultado(int usuario, boolean registrarExito, String accion, Operacion<Boolean> operacion)
            throws SQLException {
        return transaccion(c -> {
            boolean realizada = operacion.ejecutar(c);
            if (!realizada || registrarExito) {
                visor.crear(c, accion, usuario, realizada ? "OK" : "RECHAZADO");
            }
            return realizada;
        });
    }

    private <T> T transaccion(Operacion<T> operacion) throws SQLException {
        try (var c = base.abrir()) {
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            c.setAutoCommit(false);
            try {
                T resultado = operacion.ejecutar(c);
                c.commit();
                return resultado;
            } catch (SQLException | RuntimeException error) {
                try {
                    c.rollback();
                } catch (SQLException fallo) {
                    error.addSuppressed(fallo);
                }
                throw error;
            }
        }
    }
}
