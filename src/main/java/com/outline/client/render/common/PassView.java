package com.outline.client.render.common;
/**
 * Matrix axis 2: <b>where the pixels land</b> - the naming follows the camera window because for the
 * no-shader side those are the same thing, but with a shader pack the axis is really the timing.
 */
public enum PassView {
   /** First person held item: replayed inside the Iris hand channel, live hand matrices. */
   FIRST_PERSON,
   /**
    * Own item held in second / third person: replayed <b>before</b> the shader chain, in place, with the live
    * world camera - the main frame graph has just finished, Iris has not run {@code finalizeLevelRendering}
    * yet, so the framebuffer still bound is the G-buffer itself (the same binding the first-person hand draws
    * into: {@code HandRenderer} only swaps the projection matrix and never rebinds).
    *
    * <p>Why this view needs its own cell at all: vanilla only runs the hand channel in first person (bytecode:
    * {@code GameRenderer.renderItemInHand} returns on {@code !cameraType.isFirstPerson()}), so the item you see
    * held in third person is <b>world</b> geometry submitted by the entity channel - never queued into the hand
    * table. Its ring still has to land in the G-buffer to come out of the post chain looking like the hand's.
    */
   HELD_IN_WORLD,
   /** Everything else in the world (display frames, drops, other holders): chain tail, after the shader chain. */
   THIRD_PERSON;
}
