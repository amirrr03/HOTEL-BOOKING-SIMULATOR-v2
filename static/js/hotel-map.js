(() => {
  // Public, no-key OSM-derived raster tiles from OSM Deutschland/FOSSGIS.
  // Keep this URL in one place so the provider can be changed without touching map logic.
  const tileUrl = "https://tile.openstreetmap.de/{z}/{x}/{y}.png";
  const tileAttribution = '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap contributors</a> · tiles by <a href="https://www.openstreetmap.de/nutzen/dienste-osm/">OSM Deutschland/FOSSGIS</a>';
  const miniMaps = [...document.querySelectorAll("[data-mini-map]")];
  const initializeMiniMap = (element) => {
    if (element.dataset.initialized) return;
    if (!window.L) return;
    element.dataset.initialized = "true";
    const latitude = Number(element.dataset.latitude);
    const longitude = Number(element.dataset.longitude);
    const map = L.map(element, {
      zoomControl: false,
      attributionControl: true,
      dragging: false,
      touchZoom: false,
      doubleClickZoom: false,
      scrollWheelZoom: false,
      keyboard: false,
      tap: false,
    }).setView([latitude, longitude], 13);
    const fallback = element.querySelector(".map-preview-fallback");
    const tiles = L.tileLayer(tileUrl, {
      maxZoom: 19,
      attribution: tileAttribution,
    }).addTo(map);
    L.circleMarker([latitude, longitude], {
      radius: 6, color: "#fff", weight: 2, fillColor: "#9b5947", fillOpacity: 1,
    }).addTo(map);
    tiles.on("tileload", () => { if (fallback) fallback.hidden = true; });
    tiles.on("tileerror", () => { if (fallback) fallback.hidden = false; });
  };
  if ("IntersectionObserver" in window) {
    const observer = new IntersectionObserver((entries) => entries.forEach((entry) => {
      if (!entry.isIntersecting) return;
      initializeMiniMap(entry.target);
      observer.unobserve(entry.target);
    }), { rootMargin: "160px" });
    miniMaps.forEach((element) => observer.observe(element));
  } else {
    miniMaps.forEach(initializeMiniMap);
  }

  const root = document.getElementById("hotel-map");
  const dataNode = document.getElementById("hotel-map-data");
  if (!root || !dataNode) return;
  let data;
  try { data = JSON.parse(dataNode.textContent); } catch (_) { return; }
  const fallback = document.getElementById("map-load-fallback");
  if (!window.L) {
    if (fallback) fallback.hidden = false;
    return;
  }

  const hotel = data.hotel;
  const places = data.places || [];
  const map = L.map(root, { scrollWheelZoom: false }).setView([hotel.latitude, hotel.longitude], 13);
  const tiles = L.tileLayer(tileUrl, {
    maxZoom: 19,
    attribution: tileAttribution,
  }).addTo(map);
  const markers = [];
  const colors = {
    Airport: "#263b57", Beach: "#4c9ca1", Mall: "#a87948",
    "Restaurant/Food": "#b66b4d", "Tourist Attraction": "#647c5e",
    Hospital: "#9b5360", "Port/Terminal": "#68788a",
  };
  const icon = (color, main = false) => L.divIcon({
    className: main ? "location-marker-main" : "location-marker",
    html: `<span style="--marker-color:${color}"></span>`,
    iconSize: main ? [26, 26] : [18, 18],
    iconAnchor: main ? [13, 13] : [9, 9],
  });
  const hotelMarker = L.marker([hotel.latitude, hotel.longitude], { icon: icon("#222b24", true), zIndexOffset: 1000 })
    .addTo(map).bindPopup(`<strong>${hotel.name}</strong><br>Fictional LuxeStay property`);
  places.forEach((place, index) => {
    const marker = L.marker([place.latitude, place.longitude], { icon: icon(colors[place.category] || "#6c766b") })
      .bindPopup(`<strong>${place.name}</strong><br>${place.category} · ${place.distance_display}`);
    marker.addTo(map);
    markers.push({ marker, place, index });
  });
  const fitPoints = [[hotel.latitude, hotel.longitude], ...places.map((place) => [place.latitude, place.longitude])];
  map.fitBounds(fitPoints, { padding: [24, 24], maxZoom: 13 });

  const listItems = [...document.querySelectorAll("#nearby-list [data-place-index]")];
  const filterButtons = [...document.querySelectorAll("[data-map-filter]")];
  const activate = (filter) => {
    filterButtons.forEach((button) => button.classList.toggle("is-active", button.dataset.mapFilter === filter));
    listItems.forEach((item) => {
      const visible = filter === "all" || item.dataset.category === filter;
      item.hidden = !visible;
    });
    markers.forEach(({ marker, place }) => {
      const visible = filter === "all" || place.category === filter;
      if (visible && !map.hasLayer(marker)) marker.addTo(map);
      if (!visible && map.hasLayer(marker)) map.removeLayer(marker);
    });
  };
  filterButtons.forEach((button) => button.addEventListener("click", () => activate(button.dataset.mapFilter)));
  listItems.forEach((item) => {
    const button = item.querySelector("[data-map-place-index]");
    button?.addEventListener("click", () => {
      const entry = markers[Number(button.dataset.mapPlaceIndex)];
      if (!entry) return;
      map.setView([entry.place.latitude, entry.place.longitude], 15);
      entry.marker.openPopup();
    });
  });
  tiles.on("tileload", () => { if (fallback) fallback.hidden = true; });
  tiles.on("tileerror", () => { if (fallback) fallback.hidden = false; });
})();
