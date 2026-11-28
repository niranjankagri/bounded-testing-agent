package com.niranjankagri.testingagent.support;

import com.niranjankagri.testingagent.reasoning.Decision;
import com.niranjankagri.testingagent.reasoning.ModelClient;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * A stand-in model that answers from a script, so tests can make the agent do exactly what they need,
 * including everything a misbehaving model might do. Each entry is either a fixed decision or a function
 * of the prompt (to react to what earlier steps observed). After the script it keeps repeating the last
 * entry, which is how the loop guards get tested.
 */
public final class ScriptedModel implements ModelClient {

    private final List<Function<Prompt, String>> answers = new ArrayList<>();
    private final List<Prompt> prompts = new ArrayList<>();

    /** Adds a decision. */
    public ScriptedModel then(Decision decision) {
        String json = Json.write(decision);
        answers.add(p -> json);
        return this;
    }

    /** Adds raw model text (for unreadable-answer tests). */
    public ScriptedModel thenRaw(String text) {
        answers.add(p -> text);
        return this;
    }

    @Override
    public Reply decide(Prompt prompt) {
        prompts.add(prompt);
        Function<Prompt, String> answer = answers.get(Math.min(prompts.size(), answers.size()) - 1);
        String raw = answer.apply(prompt);
        return new Reply(com.niranjankagri.testingagent.reasoning.Decisions.parse(raw), raw, 100, 20, 1,
                model(), false);
    }

    /** Every prompt the loop sent, in order. */
    public List<Prompt> prompts() {
        return List.copyOf(prompts);
    }

    @Override
    public String model() {
        return "scripted";
    }
}
