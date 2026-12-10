package com.shadrin.sales_helper.coach;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Stateless entry point for testing prompts and the playbook without the desktop client.
 */
@RestController
@RequestMapping("/api/coach")
@RequiredArgsConstructor
public class CoachController {

    private final TipEngineService tipEngine;

    @PostMapping("/tips")
    public TipResult tips(@RequestBody List<TranscriptSegment> transcript) {
        return tipEngine.suggest(transcript);
    }
}
