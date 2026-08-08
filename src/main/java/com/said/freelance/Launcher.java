package com.said.freelance;

public class Launcher {
    
    /**
     * This acts as the absolute entry point for the compiled executable.
     * By not extending javafx.application.Application in this class, 
     * we trick the JVM into loading the JavaFX runtime from our fat JAR 
     * before it officially launches the main application.
     */
    public static void main(String[] args) {
        Main.main(args);
    }
}
