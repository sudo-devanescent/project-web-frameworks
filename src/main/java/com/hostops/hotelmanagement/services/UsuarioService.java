package com.hostops.hotelmanagement.services;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.hostops.hotelmanagement.models.Rol;
import com.hostops.hotelmanagement.models.Usuario;
import com.hostops.hotelmanagement.repositories.ReservaRepository;
import com.hostops.hotelmanagement.repositories.RolRepository;
import com.hostops.hotelmanagement.repositories.UsuarioRepository;
import com.hostops.hotelmanagement.security.SesionRevocadaEvent;
import com.hostops.hotelmanagement.services.dto.UsuarioComando;
import com.hostops.hotelmanagement.services.dto.UsuarioDto;
import com.hostops.hotelmanagement.services.exception.ConflictoException;
import com.hostops.hotelmanagement.services.exception.DatosInvalidosException;
import com.hostops.hotelmanagement.services.exception.RecursoNoEncontradoException;
import com.hostops.hotelmanagement.services.exception.ReglaNegocioException;
import com.hostops.hotelmanagement.services.exception.TraductorErroresIntegridad;

import jakarta.persistence.EntityManager;

@Service
@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
public class UsuarioService {

	private static final String ROL_ADMINISTRADOR = "administrador";
	private static final int LONGITUD_MINIMA_CONTRASENA = 8;
	private static final int LONGITUD_MAXIMA_HASH_BYTES = 72;

	private final UsuarioRepository usuarioRepository;
	private final RolRepository rolRepository;
	private final ReservaRepository reservaRepository;
	private final TraductorErroresIntegridad traductor;
	private final ApplicationEventPublisher eventPublisher;
	private final EntityManager entityManager;
	private final PasswordEncoder passwordEncoder;

	public UsuarioService(UsuarioRepository usuarioRepository, RolRepository rolRepository,
			ReservaRepository reservaRepository, TraductorErroresIntegridad traductor,
			ApplicationEventPublisher eventPublisher, EntityManager entityManager,
			PasswordEncoder passwordEncoder) {
		this.usuarioRepository = usuarioRepository;
		this.rolRepository = rolRepository;
		this.reservaRepository = reservaRepository;
		this.traductor = traductor;
		this.eventPublisher = eventPublisher;
		this.entityManager = entityManager;
		this.passwordEncoder = passwordEncoder;
	}

	public List<UsuarioDto> listar() {
		return usuarioRepository.findAll(Sort.by("nombreUsuario")).stream()
				.map(UsuarioDto::desde)
				.toList();
	}

	public UsuarioDto obtener(Integer idUsuario) {
		Usuario usuario = usuarioRepository.findById(idUsuario)
				.orElseThrow(() -> new RecursoNoEncontradoException("No existe el usuario indicado."));
		return UsuarioDto.desde(usuario);
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public UsuarioDto crear(UsuarioComando comando) {
		validarComando(comando);
		String hashContrasena = codificarContrasena(comando.contrasena(), true);
		Rol rol = obtenerRol(comando.idRol());
		String nombreUsuario = comando.nombreUsuario().trim();
		String correo = comando.correo().trim();
		if (usuarioRepository.existsByNombreUsuario(nombreUsuario)) {
			throw new ConflictoException("Ya existe un usuario con ese nombre de usuario.");
		}
		if (usuarioRepository.existsByCorreo(correo)) {
			throw new ConflictoException("Ya existe un usuario con ese correo.");
		}

		Usuario usuario = new Usuario();
		usuario.setRol(rol);
		usuario.setNombreUsuario(nombreUsuario);
		usuario.setNombreCompleto(comando.nombreCompleto().trim());
		usuario.setCorreo(correo);
		usuario.setContrasenaHash(hashContrasena);
		usuario.setActivo(comando.activo());
		try {
			Usuario guardado = usuarioRepository.saveAndFlush(usuario);
			entityManager.refresh(guardado);
			return UsuarioDto.desde(guardado);
		} catch (DataIntegrityViolationException excepcion) {
			throw traductor.traducir(excepcion);
		}
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public UsuarioDto actualizar(Integer idUsuario, UsuarioComando comando) {
		bloquearAdministradoresActivos();
		Usuario usuario = usuarioRepository.findByIdForUpdate(idUsuario)
				.orElseThrow(() -> new RecursoNoEncontradoException("No existe el usuario indicado."));
		validarComando(comando);
		String hashNuevo = codificarContrasena(comando.contrasena(), false);
		Rol rol = obtenerRol(comando.idRol());
		String nombreUsuario = comando.nombreUsuario().trim();
		String correo = comando.correo().trim();
		if (usuarioRepository.existsByNombreUsuarioAndIdUsuarioNot(nombreUsuario, idUsuario)) {
			throw new ConflictoException("Ya existe un usuario con ese nombre de usuario.");
		}
		if (usuarioRepository.existsByCorreoAndIdUsuarioNot(correo, idUsuario)) {
			throw new ConflictoException("Ya existe un usuario con ese correo.");
		}

		boolean eraAdministradorActivo = esAdministradorActivo(usuario);
		Integer idRolAnterior = usuario.getRol().getIdRol();
		String hashAnterior = usuario.getContrasenaHash();
		Boolean activoAnterior = usuario.getActivo();
		Boolean activo = comando.activo() != null ? comando.activo() : usuario.getActivo();
		boolean seraAdministradorActivo = Boolean.TRUE.equals(activo) && esRolAdministrador(rol);
		if (eraAdministradorActivo && !seraAdministradorActivo
				&& usuarioRepository.countByRol_NombreAndActivoTrue(ROL_ADMINISTRADOR) <= 1) {
			throw new ReglaNegocioException("Debe existir al menos un administrador activo.");
		}

		usuario.setRol(rol);
		usuario.setNombreUsuario(nombreUsuario);
		usuario.setNombreCompleto(comando.nombreCompleto().trim());
		usuario.setCorreo(correo);
		if (hashNuevo != null) {
			usuario.setContrasenaHash(hashNuevo);
		}
		usuario.setActivo(activo);
		boolean contrasenaCambiada = hashNuevo != null
				&& !Objects.equals(hashAnterior, hashNuevo);
		boolean debeRevocar = !Objects.equals(idRolAnterior, rol.getIdRol())
				|| contrasenaCambiada
				|| (!Boolean.TRUE.equals(activo) && !Objects.equals(activoAnterior, activo));
		try {
			Usuario guardado = usuarioRepository.saveAndFlush(usuario);
			entityManager.refresh(guardado);
			if (debeRevocar) {
				eventPublisher.publishEvent(new SesionRevocadaEvent(idUsuario));
			}
			return UsuarioDto.desde(guardado);
		} catch (DataIntegrityViolationException excepcion) {
			throw traductor.traducir(excepcion);
		}
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public UsuarioDto cambiarActivo(Integer idUsuario, Boolean activo) {
		if (activo == null) {
			throw new DatosInvalidosException("El estado activo es obligatorio.");
		}
		bloquearAdministradoresActivos();
		Usuario usuario = usuarioRepository.findByIdForUpdate(idUsuario)
				.orElseThrow(() -> new RecursoNoEncontradoException("No existe el usuario indicado."));
		if (esAdministradorActivo(usuario) && !activo
				&& usuarioRepository.countByRol_NombreAndActivoTrue(ROL_ADMINISTRADOR) <= 1) {
			throw new ReglaNegocioException("Debe existir al menos un administrador activo.");
		}

		usuario.setActivo(activo);
		try {
			Usuario guardado = usuarioRepository.saveAndFlush(usuario);
			entityManager.refresh(guardado);
			if (!Boolean.TRUE.equals(activo)) {
				eventPublisher.publishEvent(new SesionRevocadaEvent(idUsuario));
			}
			return UsuarioDto.desde(guardado);
		} catch (DataIntegrityViolationException excepcion) {
			throw traductor.traducir(excepcion);
		}
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public void eliminar(Integer idUsuario) {
		bloquearAdministradoresActivos();
		Usuario usuario = usuarioRepository.findByIdForUpdate(idUsuario)
				.orElseThrow(() -> new RecursoNoEncontradoException("No existe el usuario indicado."));
		if (esAdministradorActivo(usuario)
				&& usuarioRepository.countByRol_NombreAndActivoTrue(ROL_ADMINISTRADOR) <= 1) {
			throw new ReglaNegocioException("Debe existir al menos un administrador activo.");
		}
		if (reservaRepository.existsByUsuarioCreador_IdUsuario(idUsuario)
				|| reservaRepository.existsByUsuarioModificador_IdUsuario(idUsuario)) {
			throw new ConflictoException(
					"El usuario tiene reservas asociadas y no se puede eliminar.");
		}

		try {
			usuarioRepository.delete(usuario);
			usuarioRepository.flush();
			eventPublisher.publishEvent(new SesionRevocadaEvent(idUsuario));
		} catch (DataIntegrityViolationException excepcion) {
			throw traductor.traducir(excepcion);
		}
	}

	private void bloquearAdministradoresActivos() {
		usuarioRepository.findActivosByRolNombreForUpdate(ROL_ADMINISTRADOR);
	}

	private Rol obtenerRol(Integer idRol) {
		return rolRepository.findById(idRol)
				.orElseThrow(() -> new RecursoNoEncontradoException("No existe el rol indicado."));
	}

	private boolean esAdministradorActivo(Usuario usuario) {
		return Boolean.TRUE.equals(usuario.getActivo()) && esRolAdministrador(usuario.getRol());
	}

	private boolean esRolAdministrador(Rol rol) {
		return rol != null && ROL_ADMINISTRADOR.equalsIgnoreCase(rol.getNombre());
	}

	private void validarComando(UsuarioComando comando) {
		if (comando == null) {
			throw new DatosInvalidosException("Los datos del usuario son obligatorios.");
		}
		if (comando.idRol() == null) {
			throw new DatosInvalidosException("El rol del usuario es obligatorio.");
		}
		validarTextoObligatorio(comando.nombreUsuario(), "El nombre de usuario es obligatorio.", 50);
		validarTextoObligatorio(comando.nombreCompleto(), "El nombre completo es obligatorio.", 120);
		validarTextoObligatorio(comando.correo(), "El correo es obligatorio.", 120);
	}

	/**
	 * Valida la contraseña en texto plano y devuelve su hash BCrypt.
	 *
	 * @param contrasena  contraseña en claro; {@code null} o en blanco significa
	 *                    no cambiar la contraseña sólo si no es obligatoria
	 * @param obligatoria {@code true} en creación: la ausencia es un error
	 * @return hash BCrypt, o {@code null} si la contraseña es opcional y no se
	 *         envía
	 * @throws DatosInvalidosException si falta siendo obligatoria o viola
	 *                                 longitud/máximo de bytes UTF-8 (límite de
	 *                                 BCrypt)
	 */
	private String codificarContrasena(String contrasena, boolean obligatoria) {
		if (contrasena == null || contrasena.isBlank()) {
			if (obligatoria) {
				throw new DatosInvalidosException("La contraseña es obligatoria.");
			}
			return null;
		}
		if (contrasena.length() < LONGITUD_MINIMA_CONTRASENA) {
			throw new DatosInvalidosException(
					"La contraseña debe tener al menos " + LONGITUD_MINIMA_CONTRASENA
							+ " caracteres.");
		}
		if (contrasena.getBytes(StandardCharsets.UTF_8).length > LONGITUD_MAXIMA_HASH_BYTES) {
			throw new DatosInvalidosException(
					"La contraseña no puede superar 72 bytes en UTF-8.");
		}
		return passwordEncoder.encode(contrasena);
	}

	private void validarTextoObligatorio(String valor, String mensaje, int longitudMaxima) {
		if (valor == null || valor.isBlank()) {
			throw new DatosInvalidosException(mensaje);
		}
		if (valor.trim().length() > longitudMaxima) {
			throw new DatosInvalidosException(mensaje.replace("es obligatorio",
					"no puede superar " + longitudMaxima + " caracteres"));
		}
	}

}
