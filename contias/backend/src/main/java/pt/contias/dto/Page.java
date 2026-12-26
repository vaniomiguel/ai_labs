package pt.contias.dto;

import java.util.List;

public record Page(List<Summary> items, boolean more) {}
