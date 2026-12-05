package com.hostops.hotelmanagement.controllers.api;

import java.net.URI;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.hostops.hotelmanagement.controllers.api.dto.UsuarioActivoRequest;
import com.hostops.hotelmanagement.controllers.api.dto.UsuarioActualizarRequest;
import com.hostops.hotelmanagement.controllers.api.dto.UsuarioCrearRequest;
import com.hostops.hotelmanagement.services.UsuarioService;
import com.hostops.hotelmanagement.services.dto.UsuarioComando;
import com.hostops.hotelmanagement.services.dto.UsuarioDto;

import jakarta.validation.Valid;

/**
 * Expone la consulta y administración de usuarios.
 */
@RestController
@RequestMapping("/api/usuarios")
@Validated
public class UsuarioApiController {

	private final UsuarioService usuarioService;

	public UsuarioApiController(UsuarioService usuarioService) {
		this.usuarioService = usuarioService;
	}

	@GetMapping
	public List<UsuarioDto> listar() {
		return usuarioService.listar();
	}

	@GetMapping("/{id}")
	public UsuarioDto obtener(@PathVariable Integer id) {
		return usuarioService.obtener(id);
	}

	@PostMapping
	public ResponseEntity<UsuarioDto> crear(@Valid @RequestBody UsuarioCrearRequest solicitud) {
		UsuarioDto creado = usuarioService.crear(new UsuarioComando(
				solicitud.idRol(),
				solicitud.nombreUsuario(),
				solicitud.nombreCompleto(),
				solicitud.correo(),
				solicitud.contrasena(),
				solicitud.activo()));
		return ResponseEntity.created(URI.create("/api/usuarios/" + creado.idUsuario()))
				.body(creado);
	}

	@PutMapping("/{id}")
	public UsuarioDto actualizar(@PathVariable Integer id,
			@Valid @RequestBody UsuarioActualizarRequest solicitud) {
		return usuarioService.actualizar(id, new UsuarioComando(
				solicitud.idRol(),
				solicitud.nombreUsuario(),
				solicitud.nombreCompleto(),
				solicitud.correo(),
				solicitud.contrasena(),
				solicitud.activo()));
	}

	@PatchMapping("/{id}/activo")
	public UsuarioDto cambiarActivo(@PathVariable Integer id,
			@Valid @RequestBody UsuarioActivoRequest solicitud) {
		return usuarioService.cambiarActivo(id, solicitud.activo());
	}

}
