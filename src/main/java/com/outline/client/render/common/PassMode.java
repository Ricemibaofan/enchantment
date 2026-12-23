package com.outline.client.render.common;
/** Matrix axis 1: shader enabled or not (the only place where the two channels may differ). */
public enum PassMode {
   /** Channel with a shader pack active: replay happens at the Iris chain tail. */
   SHADER,
   /** Channel without a shader pack: replay happens right after vanilla / in place for hands. */
   NO_SHADER;
}
