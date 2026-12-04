(() => {
  const showImageFallback = (image) => {
    const label = image.dataset.fallbackLabel || image.alt || "Philippines hotel";
    let placeholder = image.nextElementSibling;
    if (!placeholder?.classList.contains("image-destination-fallback")) {
      placeholder = document.createElement("span");
      placeholder.className = "image-destination-fallback";
      placeholder.setAttribute("role", "img");
      placeholder.setAttribute("aria-label", label);
      const rect = image.getBoundingClientRect();
      placeholder.style.width = `${rect.width || image.width || 320}px`;
      placeholder.style.height = `${rect.height || image.height || 220}px`;
      image.insertAdjacentElement("afterend", placeholder);
    }
    placeholder.textContent = label;
    placeholder.setAttribute("aria-label", label);
    image.hidden = true;
  };
  const watchImage = (image) => {
    image.addEventListener("error", () => showImageFallback(image));
    image.addEventListener("load", () => {
      const placeholder = image.nextElementSibling;
      if (placeholder?.classList.contains("image-destination-fallback")) placeholder.remove();
      image.hidden = false;
    });
    if (image.complete && image.naturalWidth === 0) showImageFallback(image);
  };
  document.querySelectorAll("img[data-fallback-label]").forEach(watchImage);

  const menuButton = document.querySelector(".menu-toggle");
  const nav = document.querySelector(".nav-links");
  if (menuButton && nav) {
    menuButton.addEventListener("click", () => {
      const open = nav.classList.toggle("is-open");
      menuButton.setAttribute("aria-expanded", String(open));
      menuButton.setAttribute(
        "aria-label",
        open ? "Close navigation" : "Open navigation",
      );
    });
    nav.addEventListener("click", (event) => {
      if (event.target.closest("a")) {
        nav.classList.remove("is-open");
        menuButton.setAttribute("aria-expanded", "false");
        menuButton.setAttribute("aria-label", "Open navigation");
      }
    });
    document.addEventListener("keydown", (event) => {
      if (event.key === "Escape" && nav.classList.contains("is-open")) {
        nav.classList.remove("is-open");
        menuButton.setAttribute("aria-expanded", "false");
        menuButton.setAttribute("aria-label", "Open navigation");
        menuButton.focus();
      }
    });
  }

  const priceForm = document.querySelector("#price-filter");
  if (priceForm) {
    const category = document.querySelector("#price-category");
    const min = document.querySelector("#min-price");
    const max = document.querySelector("#max-price");
    const slider = document.querySelector("#price-slider");
    const sliderValue = document.querySelector("#slider-value");
    const categories = {
      budget: [500, 1500],
      affordable: [1501, 3000],
      "mid-range": [3001, 5000],
      premium: [5001, 10000],
      luxury: [10001, 20000],
      "ultra-luxury": [20001, 50000],
    };
    const displaySliderValue = () => {
      sliderValue.textContent = `₱${Number(slider.value).toLocaleString("en-PH")}`;
    };
    category.addEventListener("change", () => {
      if (!category.value) return;
      const [low, high] = categories[category.value];
      min.value = low;
      max.value = high;
      slider.value = high;
      displaySliderValue();
    });
    slider.addEventListener("input", () => {
      max.value = slider.value;
      category.value = "";
      displaySliderValue();
    });
    min.addEventListener("input", () => {
      category.value = "";
    });
    max.addEventListener("input", () => {
      category.value = "";
      slider.value = Math.min(50000, Math.max(500, Number(max.value || 50000)));
      displaySliderValue();
    });
    displaySliderValue();
  }

  const sortSelect = document.querySelector("#sort");
  if (sortSelect) {
    sortSelect.addEventListener("change", () => {
      sortSelect.form?.requestSubmit();
    });
  }

  const searchCheckIn = document.querySelector(
    '.search-form input[name="check_in"]',
  );
  const searchCheckOut = document.querySelector(
    '.search-form input[name="check_out"]',
  );
  const checkIn = document.querySelector("#check-in");
  const checkOut = document.querySelector("#check-out");
  const updateCheckoutRange = (start, end) => {
    if (!start?.value || !end) return;
    const next = new Date(`${start.value}T12:00:00`);
    const last = new Date(next);
    next.setDate(next.getDate() + 1);
    last.setDate(last.getDate() + 30);
    const minimum = next.toISOString().slice(0, 10);
    const maximum = last.toISOString().slice(0, 10);
    end.min = minimum;
    end.max = maximum;
    if (!end.value || end.value < minimum) end.value = minimum;
    if (end.value > maximum) end.value = maximum;
  };
  if (searchCheckIn && searchCheckOut) {
    updateCheckoutRange(searchCheckIn, searchCheckOut);
    searchCheckIn.addEventListener("change", () =>
      updateCheckoutRange(searchCheckIn, searchCheckOut),
    );
  }
  if (checkIn && checkOut) {
    updateCheckoutRange(checkIn, checkOut);
    checkIn.addEventListener("change", () =>
      updateCheckoutRange(checkIn, checkOut),
    );
  }

  document.querySelectorAll("[data-room-gallery]").forEach((gallery) => {
    const photos = [...gallery.querySelectorAll("[data-gallery-thumb]")].map((thumb) => {
      const image = thumb.querySelector("img");
      return { src: image.src, alt: image.alt, label: thumb.textContent.trim().replace(/\s+/g, " "), thumb };
    });
    if (!photos.length) return;
    const main = gallery.querySelector("[data-gallery-main]");
    const lightboxImage = gallery.querySelector("[data-gallery-lightbox-image]");
    const count = gallery.querySelector("[data-gallery-count]");
    const label = gallery.querySelector("[data-gallery-label]");
    const lightboxLabel = gallery.querySelector("[data-gallery-lightbox-label]");
    const lightboxCount = gallery.querySelector("[data-gallery-lightbox-count]");
    const dialog = gallery.querySelector("[data-gallery-dialog]");
    let active = 0;
    const show = (index) => {
      active = (index + photos.length) % photos.length;
      const photo = photos[active];
      main.src = photo.src;
      main.alt = photo.thumb.dataset.alt;
      if (lightboxImage) { lightboxImage.src = photo.src; lightboxImage.alt = main.alt; }
      label.textContent = photo.label;
      count.textContent = `${active + 1} / ${photos.length}`;
      if (lightboxLabel) lightboxLabel.textContent = photo.label;
      if (lightboxCount) lightboxCount.textContent = `${active + 1} / ${photos.length}`;
      photos.forEach((item, i) => {
        item.thumb.classList.toggle("is-active", i === active);
        item.thumb.setAttribute("aria-pressed", String(i === active));
      });
    };
    gallery.querySelectorAll("[data-gallery-thumb]").forEach((thumb, index) => thumb.addEventListener("click", () => show(index)));
    gallery.querySelectorAll("[data-gallery-prev]").forEach((button) => button.addEventListener("click", (event) => { event.stopPropagation(); show(active - 1); }));
    gallery.querySelectorAll("[data-gallery-next]").forEach((button) => button.addEventListener("click", (event) => { event.stopPropagation(); show(active + 1); }));
    gallery.querySelectorAll("[data-gallery-open]").forEach((button) => button.addEventListener("click", () => {
      if (typeof dialog.showModal === "function") dialog.showModal();
      else dialog.setAttribute("open", "");
      gallery.querySelector("[data-gallery-close]").focus();
    }));
    gallery.querySelector("[data-gallery-close]").addEventListener("click", () => dialog.close());
    dialog.addEventListener("click", (event) => { if (event.target === dialog) dialog.close(); });
    gallery.addEventListener("keydown", (event) => {
      if (event.key === "ArrowLeft") { event.preventDefault(); show(active - 1); }
      if (event.key === "ArrowRight") { event.preventDefault(); show(active + 1); }
    });
    let touchStartX = null;
    const swipeTarget = gallery.querySelector(".gallery-main-wrap");
    swipeTarget.addEventListener("touchstart", (event) => { touchStartX = event.changedTouches[0].clientX; }, { passive: true });
    swipeTarget.addEventListener("touchend", (event) => {
      if (touchStartX === null) return;
      const delta = event.changedTouches[0].clientX - touchStartX;
      if (Math.abs(delta) > 45) show(active + (delta < 0 ? 1 : -1));
      touchStartX = null;
    }, { passive: true });
    gallery.querySelectorAll("img").forEach((image) => {
      if (!image.dataset.fallbackLabel) image.dataset.fallbackLabel = gallery.dataset.placeholderLabel;
      watchImage(image);
    });
    show(0);
  });

  const subtotal = document.querySelector("#subtotal");
  const total = document.querySelector("#estimate-total");
  const nightCount = document.querySelector("#night-count");
  const roomCount = document.querySelector('select[name="room_count"]');
  if (subtotal && total && nightCount && checkIn && checkOut && roomCount) {
    const rate = Number(subtotal.dataset.rate);
    const category = subtotal.dataset.category;
    const recalculate = () => {
      if (!checkIn.value || !checkOut.value) return;
      const start = new Date(`${checkIn.value}T12:00:00`);
      const end = new Date(`${checkOut.value}T12:00:00`);
      const nights = Math.max(1, Math.round((end - start) / 86400000));
      const rooms = Number(roomCount.value);
      let sum = 0;
      const nightLines = [];
      for (let index = 0; index < nights; index += 1) {
        const day = new Date(start);
        day.setDate(start.getDate() + index);
        const weekendSupplement =
          category === "Deluxe Room" &&
          (day.getDay() === 5 || day.getDay() === 6);
        const nightlyRate = weekendSupplement ? Math.trunc(rate * 1.1) : rate;
        sum += nightlyRate * rooms;
        nightLines.push(
          `${day.toLocaleDateString("en-PH", { day: "2-digit", month: "short", year: "numeric" })} · \u20b1${nightlyRate.toLocaleString("en-PH")} / room${weekendSupplement ? " (Fri/Sat +10%)" : ""} · ${rooms} room${rooms === 1 ? "" : "s"}`,
        );
      }

      const formatted = `₱${sum.toLocaleString("en-PH")}`;
      subtotal.textContent = formatted;
      total.textContent = formatted;
      const breakdown = document.querySelector(".nightly-lines");
      if (breakdown) {
        breakdown.replaceChildren(
          ...nightLines.map((line) => {
            const row = document.createElement("div");
            row.textContent = line;
            return row;
          }),
        );
      }
      nightCount.textContent = String(nights);
      const roomCountDisplay = document.querySelector("#room-count-display");
      if (roomCountDisplay) roomCountDisplay.textContent = String(rooms);
    };
    [checkIn, checkOut, roomCount].forEach((element) =>
      element.addEventListener("change", recalculate),
    );
    recalculate();
  }

  document.querySelectorAll("[data-confirm]").forEach((button) => {
    button.addEventListener("click", (event) => {
      if (!window.confirm(button.dataset.confirm)) event.preventDefault();
    });
  });

  document.querySelectorAll("form[data-loading-label]").forEach((form) => {
    form.addEventListener("submit", (event) => {
      if (!form.reportValidity()) {
        event.preventDefault();
        return;
      }
      const button = event.submitter || form.querySelector('[type="submit"]');
      if (!button || button.disabled) return;
      const label = form.dataset.loadingLabel;
      button.disabled = true;
      button.setAttribute("aria-busy", "true");
      const textNode = [...button.childNodes].find(
        (node) => node.nodeType === Node.TEXT_NODE && node.textContent.trim(),
      );
      if (textNode) textNode.textContent = `${label} `;
    });
  });
})();
