package gottsch.modsyncinator.client.ui;

import javafx.scene.Node;

/**
 * One page of the window.
 *
 * @author Mark Gottschling on 12/19/2026
 */
interface View {
    Node node();

    /** Called when another page replaces this one; late results must then be ignored. */
    void close();
}
