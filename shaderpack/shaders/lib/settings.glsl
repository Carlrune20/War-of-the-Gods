#ifndef SETTINGS_GLSL
#define SETTINGS_GLSL

// Options shown in Video Settings > Shaders > Shader Options.

#define BLOOM_STRENGTH 1.0 // How brightly lava, embers and glowing eyes bloom. [0.0 0.25 0.5 0.75 1.0 1.25 1.5 2.0]
#define FORINTHRY_GLOW 1.0 // How much the ash over Forinthry glows red with the lava below, lighting its night. [0.0 0.25 0.5 0.75 1.0 1.25 1.5 2.0]
#define COLOR_GRADING // Each map's own colours. Off shows the world in plain colours.
#define FIRE_LIGHTS 16 // How many fire arrows at once light what is round them, the nearest first. More costs frame rate. [0 4 8 16 24 32 48 64]
#define VIGNETTE 1.0 // How much the edges of the screen darken. [0.0 0.5 1.0 1.5 2.0]

#endif
