package com.puntocoma.back.lector;

import com.puntocoma.back.dto.LectorDtos;
import com.puntocoma.back.security.UsuarioAutenticado;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** HU-09: visualizador de libros digitales. Sólo para compradores, el dueño o staff. */
@RestController
@RequestMapping("/api/lector")
public class LectorController {

    private final LectorService lectorService;

    public LectorController(LectorService lectorService) {
        this.lectorService = lectorService;
    }

    /** Progreso de todos mis libros (para mostrar "% leído" en la Biblioteca). */
    @GetMapping("/progreso")
    public List<LectorDtos.Progreso> progresos(@AuthenticationPrincipal UsuarioAutenticado actual) {
        return lectorService.misProgresos(actual.id());
    }

    @GetMapping("/{libroId}")
    public LectorDtos.Info info(@PathVariable Long libroId, @AuthenticationPrincipal UsuarioAutenticado actual) {
        return lectorService.info(libroId, actual);
    }

    @GetMapping("/{libroId}/paginas/{numero}")
    public LectorDtos.Pagina pagina(@PathVariable Long libroId, @PathVariable int numero,
                                    @AuthenticationPrincipal UsuarioAutenticado actual) {
        return lectorService.pagina(libroId, numero, actual);
    }

    @PutMapping("/{libroId}/progreso")
    public LectorDtos.Progreso guardar(@PathVariable Long libroId, @Valid @RequestBody LectorDtos.ProgresoRequest req,
                                       @AuthenticationPrincipal UsuarioAutenticado actual) {
        return lectorService.guardar(libroId, req.pagina(), actual);
    }
}
