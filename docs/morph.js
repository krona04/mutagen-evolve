(() => {
  const $ = (id) => document.getElementById(id);
  const data = JSON.parse($("morph-data").textContent);
  const viewer = document.querySelector(".viewer");
  const image = $("morph-image");
  const slider = $("morph-slider");
  const buttons = [...viewer.querySelectorAll("[data-strain]")];
  let strain = "spider";
  let timer;

  const url = (id, stage) => `${data.base}${id}-${stage}.webp`;

  function show() {
    const form = data.strains[strain];
    const stage = data.stages[slider.value - 1];
    viewer.style.setProperty("--c", form.color);
    image.src = url(strain, slider.value);
    image.alt = `${form.name} · ${stage.n}. ${stage.name}`;
    image.classList.remove("changed");
    void image.offsetWidth;
    image.classList.add("changed");
    $("morph-name").textContent = form.name;
    $("morph-role").textContent = form.role;
    $("morph-num").textContent = stage.n;
    $("morph-stage").textContent = stage.name;
    $("morph-range").textContent = stage.range;
    $("morph-text").textContent = stage.text;
    slider.setAttribute("aria-valuetext", `${stage.n}. ${stage.name}, ${stage.range}`);
    for (const button of buttons) button.setAttribute("aria-pressed", String(button.dataset.strain === strain));
  }

  function preload() {
    for (let stage = 1; stage <= 5; stage++) new Image().src = url(strain, stage);
  }

  // Walk through the stages once, the way a transformation goes, until the visitor takes over.
  function play() {
    clearInterval(timer);
    if (matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    slider.value = 1;
    show();
    timer = setInterval(() => {
      slider.value = Number(slider.value) + 1;
      show();
      if (slider.value === "5") clearInterval(timer);
    }, 900);
  }

  slider.addEventListener("input", () => {
    clearInterval(timer);
    show();
  });
  for (const button of buttons) {
    button.addEventListener("click", () => {
      strain = button.dataset.strain;
      preload();
      play();
      show();
    });
  }
  for (const part of viewer.querySelectorAll("[hidden]")) part.hidden = false;

  new IntersectionObserver((entries, observer) => {
    if (!entries[0].isIntersecting) return;
    observer.disconnect();
    preload();
    play();
  }, { threshold: 0.45 }).observe(viewer);
})();
