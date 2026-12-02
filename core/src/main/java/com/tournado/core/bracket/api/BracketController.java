package com.tournado.core.bracket.api;

import com.tournado.core.bracket.api.dto.BracketResponse;
import com.tournado.core.bracket.api.dto.GenerateBracketResponse;
import com.tournado.core.bracket.api.dto.StandingsResponse;
import com.tournado.core.bracket.service.BracketService;
import com.tournado.core.bracket.service.StandingsCsvExportService;
import com.tournado.core.common.security.CurrentUserProvider;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tournaments")
public class BracketController {

    private static final MediaType TEXT_CSV_UTF8 = MediaType.parseMediaType("text/csv;charset=UTF-8");

    private final BracketService bracketService;
    private final StandingsCsvExportService standingsCsvExportService;
    private final CurrentUserProvider currentUserProvider;

    public BracketController(
            BracketService bracketService,
            StandingsCsvExportService standingsCsvExportService,
            CurrentUserProvider currentUserProvider) {
        this.bracketService = bracketService;
        this.standingsCsvExportService = standingsCsvExportService;
        this.currentUserProvider = currentUserProvider;
    }

    @PostMapping("/{tournamentId}/generate-bracket")
    public ResponseEntity<GenerateBracketResponse> generateBracket(@PathVariable UUID tournamentId) {
        UUID actorUserId = currentUserProvider.requireCurrentUser().userId();
        GenerateBracketResponse response = bracketService.generateBracket(tournamentId, actorUserId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{tournamentId}/bracket")
    public ResponseEntity<BracketResponse> getBracket(@PathVariable UUID tournamentId) {
        return ResponseEntity.ok(bracketService.getBracket(tournamentId));
    }

    @GetMapping("/{tournamentId}/standings")
    public ResponseEntity<StandingsResponse> getStandings(@PathVariable UUID tournamentId) {
        return ResponseEntity.ok(bracketService.getStandings(tournamentId));
    }

    @GetMapping("/{tournamentId}/standings/export")
    public ResponseEntity<byte[]> exportStandingsCsv(@PathVariable UUID tournamentId) {
        UUID actorUserId = currentUserProvider.requireCurrentUser().userId();
        byte[] csvBytes = standingsCsvExportService.exportStandingsCsv(tournamentId, actorUserId);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_CSV_UTF8);
        headers.setContentDisposition(
                ContentDisposition.attachment().filename("tournament-" + tournamentId + "-standings.csv").build());
        return new ResponseEntity<>(csvBytes, headers, HttpStatus.OK);
    }
}