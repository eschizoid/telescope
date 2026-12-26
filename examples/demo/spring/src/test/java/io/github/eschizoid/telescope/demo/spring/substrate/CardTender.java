package io.github.eschizoid.telescope.demo.spring.substrate;


/** A card tender. */
public record CardTender(String number, String holder) implements Tender {}
