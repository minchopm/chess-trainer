import { Vector2, type WebGLRenderer, type Scene, type PerspectiveCamera } from 'three';
import { EffectComposer } from 'three/examples/jsm/postprocessing/EffectComposer.js';
import { RenderPass } from 'three/examples/jsm/postprocessing/RenderPass.js';
import { UnrealBloomPass } from 'three/examples/jsm/postprocessing/UnrealBloomPass.js';
import { OutputPass } from 'three/examples/jsm/postprocessing/OutputPass.js';

export function gameLighting(renderer: WebGLRenderer, scene: Scene, camera: PerspectiveCamera) {
  if (!renderer.extensions.has('EXT_color_buffer_float')) {
    return { draw: () => renderer.render(scene, camera), resize() {}, dispose() {} };
  }
  const composer = new EffectComposer(renderer);
  const world = new RenderPass(scene, camera);
  const bloom = new UnrealBloomPass(new Vector2(1, 1), 0.34, 0.65, 0.93);
  const output = new OutputPass();
  composer.addPass(world);
  composer.addPass(bloom);
  composer.addPass(output);
  return {
    draw(parlour: boolean) {
      bloom.strength = parlour ? 0.14 : 0.34;
      bloom.threshold = parlour ? 0.97 : 0.93;
      composer.render();
    },
    resize(width: number, height: number) { composer.setSize(width, height); },
    dispose() { bloom.dispose(); output.dispose(); composer.dispose(); },
  };
}
