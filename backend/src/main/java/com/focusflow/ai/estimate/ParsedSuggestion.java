package com.focusflow.ai.estimate;

import java.math.BigInteger;
import java.util.List;

/** The model's reply after JSON parsing, before validation. */
public record ParsedSuggestion(int minutes, String reason, List<BigInteger> basedOnTaskIds) {}
