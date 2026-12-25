package dev.allofus.fusioncore.loading;

import java.util.Locale;

/**
 * Turns the steps of the launch into one percentage that never goes back. Each step owns a slice of the bar, sized by
 * how long it usually takes, and moves inside it only when it reports real progress.
 */
public final class LoadingProgress {
    public enum Step {
        MODS(0, 0), START(3, 2), FILES(6, 3), DOWNLOAD(14, 7), RUNTIME(24, 15), PREPARE(34, 20), LAUNCH(34, 88), GAME(42, 90), DONE(100, 100);

        private final int normal;
        private final int firstTime;

        Step(int normal, int firstTime) {
            this.normal = normal;
            this.firstTime = firstTime;
        }
    }

    private static float current;
    private static boolean firstTime;

    private LoadingProgress() {
    }

    /** A new launch. */
    public static synchronized void restart() {
        current = 0;
        firstTime = false;
    }

    /** The first launch of each game version adapts the game, which takes most of the time. */
    public static synchronized void setFirstTime(boolean value) {
        firstTime = value;
    }

    public static synchronized float reach(Step step, float fraction) {
        float from = firstTime ? step.firstTime : step.normal;
        float to = from;
        if (step != Step.DONE) {
            Step next = Step.values()[step.ordinal() + 1];
            to = firstTime ? next.firstTime : next.normal;
        }
        current = Math.max(current, (from + (to - from) * Math.max(0, Math.min(1, fraction))) / 100);
        return current;
    }

    /** BepInEx does not say how many messages it will send, so each one takes a part of what is left. */
    public static synchronized float advanceGame() {
        reach(Step.GAME, 0);
        current += (0.99f - current) * 0.3f;
        return current;
    }

    public static synchronized float current() {
        return current;
    }

    /** The messages of BepInEx in the words of the launcher. The original stays in the log. */
    public static String describe(String message) {
        String text = message.toLowerCase(Locale.ROOT);
        if (text.startsWith("loading ")) return "Carregando " + message.substring(8).replaceAll("[\\[\\].…]+$|^\\[", "");
        if (text.contains("interop")) return "Adaptando o jogo aos mods";
        if (text.contains("chainloader")) return "Ligando os mods";
        return "Preparando os mods";
    }
}
