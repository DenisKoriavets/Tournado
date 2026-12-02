package com.tournado.core.tournaments.api;

import com.tournado.core.common.security.AuthenticatedUser;
import com.tournado.core.common.security.CurrentUserProvider;
import com.tournado.core.tournaments.api.dto.CreateTournamentRequest;
import com.tournado.core.tournaments.api.dto.TournamentResponse;
import com.tournado.core.tournaments.api.dto.TournamentSummaryResponse;
import com.tournado.core.tournaments.service.TournamentService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tournaments")
public class TournamentController {

    private final TournamentService tournamentService;
    private final CurrentUserProvider currentUserProvider;

    public TournamentController(TournamentService tournamentService, CurrentUserProvider currentUserProvider) {
        this.tournamentService = tournamentService;
        this.currentUserProvider = currentUserProvider;
    }

    @PostMapping
    public ResponseEntity<TournamentResponse> createTournament(@Valid @RequestBody CreateTournamentRequest request) {
        UUID creatorUserId = currentUserProvider.requireCurrentUser().userId();
        TournamentResponse response = tournamentService.createTournament(request, creatorUserId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<List<TournamentSummaryResponse>> getTournaments() {
        List<TournamentSummaryResponse> response = tournamentService.getTournaments();
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{id}")
    public ResponseEntity<TournamentResponse> getTournamentById(@PathVariable UUID id) {
        UUID viewerUserId = currentUserProvider.findCurrentUser()
                .map(AuthenticatedUser::userId)
                .orElse(null);
        TournamentResponse response = tournamentService.getTournamentById(id, viewerUserId);
        return ResponseEntity.ok(response);
    }
}
