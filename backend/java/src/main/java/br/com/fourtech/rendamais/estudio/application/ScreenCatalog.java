package br.com.fourtech.rendamais.estudio.application;

import java.util.List;

/** Telas do menu (docs/backend/b01/menu.json): os destinos possíveis dos botões "abrir tela" e "abrir lista". */
public interface ScreenCatalog {

    record Screen(String window, String label, String module) { }

    List<Screen> screens();

    default boolean exists(String window) {
        return screens().stream().anyMatch(s -> s.window().equals(window));
    }
}
