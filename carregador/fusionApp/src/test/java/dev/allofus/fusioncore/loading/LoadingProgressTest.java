package dev.allofus.fusioncore.loading;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import dev.allofus.fusioncore.loading.LoadingProgress.Step;

public class LoadingProgressTest {
    @Before public void restart() {
        LoadingProgress.restart();
    }

    @Test public void neverGoesBackAndEndsAt100() {
        for (boolean firstTime : new boolean[]{true, false}) {
            LoadingProgress.restart();
            float last = 0;
            for (Step step : Step.values()) {
                if (step == Step.FILES) LoadingProgress.setFirstTime(firstTime);
                for (float part = 0; part <= 1; part += 0.25f) {
                    float now = LoadingProgress.reach(step, part);
                    assertTrue(step + " " + part, now >= last && now <= 1);
                    last = now;
                }
            }
            assertEquals(1, last, 0);
        }
    }

    @Test public void anEarlierStepDoesNotPullTheBarBack() {
        float later = LoadingProgress.reach(Step.RUNTIME, 0);
        assertEquals(later, LoadingProgress.reach(Step.START, 0), 0);
    }

    @Test public void theFirstTimeGivesMostOfTheBarToThePreparation() {
        LoadingProgress.setFirstTime(true);
        float start = LoadingProgress.reach(Step.PREPARE, 0);
        assertTrue(LoadingProgress.reach(Step.PREPARE, 1) - start > 0.6f);
    }

    @Test public void messagesOfTheGameAdvanceWithoutReaching100() {
        float last = LoadingProgress.reach(Step.GAME, 0);
        for (int i = 0; i < 10; i++) {
            float now = LoadingProgress.advanceGame();
            assertTrue(now > last && now < 0.995f);
            last = now;
        }
    }

    @Test public void messagesAreInPortuguese() {
        assertEquals("Carregando PartyMod 0.20.8", LoadingProgress.describe("Loading [PartyMod 0.20.8]"));
        assertEquals("Carregando PartyMod", LoadingProgress.describe("Loading PartyMod..."));
        assertEquals("Ligando os mods", LoadingProgress.describe("Running Chainloader..."));
        assertEquals("Adaptando o jogo aos mods", LoadingProgress.describe("Generating interop assemblies"));
        assertEquals("Preparando os mods", LoadingProgress.describe("Something else"));
    }
}
