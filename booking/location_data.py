"""Curated, public-location coordinates for the fictional LuxeStay catalog.

Hotel pins are simulated points in each destination. Nearby entries are real
landmarks and visitor services; they are not hotel affiliates.
"""

# A nearby place is (name, category, latitude, longitude, travel_mode).
_CEBU_CITY = (
    ("Ayala Center Cebu", "Mall", 10.3181, 123.9053, "drive"),
    ("Basilica Minore del Santo Niño", "Tourist Attraction", 10.2944, 123.9019, "drive"),
    ("Fuente Osmeña Circle", "Tourist Attraction", 10.3103, 123.8917, "drive"),
    ("Mactan-Cebu International Airport", "Airport", 10.3075, 123.9789, "drive"),
    ("Cebu IT Park", "Restaurant/Food", 10.3299, 123.9061, "drive"),
    ("Chong Hua Hospital", "Hospital", 10.3099, 123.8910, "drive"),
    ("Cebu Port Authority Passenger Terminal", "Port/Terminal", 10.2967, 123.9063, "drive"),
)
_MACTAN = (
    ("Mactan-Cebu International Airport", "Airport", 10.3075, 123.9789, "drive"),
    ("Mactan Newtown Beach", "Beach", 10.3026, 124.0200, "drive"),
    ("Mactan Shrine", "Tourist Attraction", 10.3111, 124.0153, "drive"),
    ("Mactan Doctors' Hospital", "Hospital", 10.3161, 123.9567, "drive"),
    ("Gaisano Grand Mall Mactan", "Mall", 10.2846, 123.9795, "drive"),
    ("Cebu Yacht Club", "Port/Terminal", 10.3073, 123.9564, "drive"),
)
_MOALBOAL = (
    ("Panagsama Beach", "Beach", 9.9414, 123.3844, "drive"),
    ("Basdaku White Beach", "Beach", 9.9403, 123.3862, "drive"),
    ("Pescador Island", "Tourist Attraction", 9.9000, 123.3450, "boat"),
    ("Moalboal Public Market", "Restaurant/Food", 9.9430, 123.3970, "drive"),
    ("Moalboal Municipal Port", "Port/Terminal", 9.9437, 123.3960, "drive"),
    ("Kawasan Falls", "Tourist Attraction", 9.8140, 123.3860, "drive"),
)
_MANILA = (
    ("Intramuros", "Tourist Attraction", 14.5915, 120.9736, "drive"),
    ("Rizal Park", "Tourist Attraction", 14.5838, 120.9780, "drive"),
    ("SM City Manila", "Mall", 14.5900, 120.9810, "drive"),
    ("Manila Doctors Hospital", "Hospital", 14.5764, 120.9828, "drive"),
    ("NAIA Terminal 3", "Airport", 14.5086, 121.0198, "drive"),
    ("Binondo Chinatown", "Restaurant/Food", 14.6000, 120.9750, "drive"),
)
_MAKATI = (
    ("Ayala Triangle Gardens", "Tourist Attraction", 14.55676, 121.02455, "walk"),
    ("Greenbelt", "Mall", 14.5523, 121.0213, "walk"),
    ("Glorietta", "Mall", 14.5511, 121.0269, "drive"),
    ("Makati Medical Center", "Hospital", 14.5590, 121.0140, "drive"),
    ("Poblacion food district", "Restaurant/Food", 14.5650, 121.0310, "drive"),
    ("NAIA Terminal 3", "Airport", 14.5086, 121.0198, "drive"),
)
_BAGUIO = (
    ("Burnham Park", "Tourist Attraction", 16.4120, 120.5930, "walk"),
    ("SM City Baguio", "Mall", 16.4086, 120.5988, "drive"),
    ("Baguio Cathedral", "Tourist Attraction", 16.4120, 120.5960, "drive"),
    ("Baguio General Hospital", "Hospital", 16.4010, 120.5960, "drive"),
    ("Mines View Park", "Tourist Attraction", 16.4080, 120.6250, "drive"),
    ("Loakan Airport", "Airport", 16.3750, 120.6190, "drive"),
)
_TAGAYTAY = (
    ("Sky Ranch Tagaytay", "Tourist Attraction", 14.1010, 120.9440, "drive"),
    ("Tagaytay Picnic Grove", "Tourist Attraction", 14.124716, 120.997795, "drive"),
    ("Mahogany Market", "Restaurant/Food", 14.1026, 120.9416, "drive"),
    ("Our Lady of Lourdes Church", "Tourist Attraction", 14.1140, 120.9620, "drive"),
    ("Ayala Malls Serin", "Mall", 14.1150, 120.9600, "drive"),
    ("Tagaytay Medical Center", "Hospital", 14.1120, 120.9560, "drive"),
)
_BORACAY = (
    ("White Beach, Station 1", "Beach", 11.9667, 121.9225, "walk"),
    ("D'Mall Boracay", "Mall", 11.9658, 121.9250, "walk"),
    ("Willy's Rock", "Tourist Attraction", 11.9731, 121.9180, "walk"),
    ("Diniwid Beach", "Beach", 11.9810, 121.9150, "drive"),
    ("Cagban Jetty Port", "Port/Terminal", 11.9498, 121.9310, "drive"),
    ("Caticlan Airport", "Airport", 11.9250, 121.9540, "drive"),
)
_EL_NIDO = (
    ("El Nido town proper", "Restaurant/Food", 11.1793, 119.3895, "drive"),
    ("Corong-Corong Beach", "Beach", 11.1740, 119.3920, "walk"),
    ("El Nido Port", "Port/Terminal", 11.1840, 119.3950, "drive"),
    ("El Nido Airport", "Airport", 11.20194, 119.41694, "drive"),
    ("Big Lagoon", "Tourist Attraction", 11.1360, 119.3090, "boat"),
    ("Lio Beach", "Beach", 11.2020, 119.4170, "drive"),
)
_CORON = (
    ("Mount Tapyas", "Tourist Attraction", 12.0000, 120.2000, "walk"),
    ("Coron Public Market", "Restaurant/Food", 11.9998, 120.2053, "walk"),
    ("Coron Port", "Port/Terminal", 11.9980, 120.2030, "walk"),
    ("Coron District Hospital", "Hospital", 12.0040, 120.2050, "drive"),
    ("Kayangan Lake", "Tourist Attraction", 11.9541, 120.2243, "boat"),
    ("Francisco B. Reyes Airport", "Airport", 12.1210, 120.1000, "drive"),
)
_PANGLAO = (
    ("Bohol-Panglao International Airport", "Airport", 9.5667, 123.7667, "drive"),
    ("Alona Beach", "Beach", 9.5439, 123.7750, "drive"),
    ("Dumaluan Beach", "Beach", 9.5280, 123.8200, "drive"),
    ("Hinagdanan Cave", "Tourist Attraction", 9.6253, 123.8011, "drive"),
    ("Bohol Bee Farm", "Restaurant/Food", 9.5790, 123.7900, "drive"),
    ("Tagbilaran City Sea Port", "Port/Terminal", 9.6500, 123.8500, "drive"),
)
_SIARGAO = (
    ("Cloud 9", "Beach", 9.81361, 126.16278, "drive"),
    ("General Luna Port", "Port/Terminal", 9.7840, 126.1610, "drive"),
    ("General Luna Public Market", "Restaurant/Food", 9.7860, 126.1610, "drive"),
    ("Sayak Airport", "Airport", 9.8590, 126.0140, "drive"),
    ("Magpupungko Rock Pools", "Tourist Attraction", 9.9690, 126.1660, "drive"),
    ("Guyam Island", "Tourist Attraction", 9.7790, 126.1600, "boat"),
)
_DAVAO = (
    ("Davao International Airport", "Airport", 7.1250, 125.6460, "drive"),
    ("Abreeza Ayala Mall", "Mall", 7.09122, 125.61134, "drive"),
    ("People's Park", "Tourist Attraction", 7.07056, 125.60861, "drive"),
    ("Davao Doctors Hospital", "Hospital", 7.0670, 125.6060, "drive"),
    ("Sasa Wharf", "Port/Terminal", 7.1330, 125.6650, "drive"),
    ("Matina Town Square", "Restaurant/Food", 7.0620, 125.6100, "drive"),
)
_VIGAN = (
    ("Calle Crisologo", "Tourist Attraction", 17.5738, 120.3863, "walk"),
    ("Plaza Salcedo", "Tourist Attraction", 17.5741, 120.3860, "walk"),
    ("Bantay Bell Tower", "Tourist Attraction", 17.5840, 120.3880, "drive"),
    ("Vigan Public Market", "Restaurant/Food", 17.5750, 120.3880, "drive"),
    ("Metro Vigan Cooperative Hospital", "Hospital", 17.5690, 120.3860, "drive"),
    ("Vigan Bus Terminal", "Port/Terminal", 17.5750, 120.3970, "drive"),
)
_BANAUE = (
    ("Banaue Rice Terraces Viewpoint", "Tourist Attraction", 16.9180, 121.0580, "drive"),
    ("Banaue Museum", "Tourist Attraction", 16.9120, 121.0550, "walk"),
    ("Banaue Public Market", "Restaurant/Food", 16.9130, 121.0620, "walk"),
    ("Banaue District Hospital", "Hospital", 16.9130, 121.0610, "drive"),
    ("Batad Rice Terraces", "Tourist Attraction", 16.9360, 121.1360, "drive"),
    ("Banaue Bus Terminal", "Port/Terminal", 16.9120, 121.0570, "walk"),
)
_LA_UNION = (
    ("Urbiztondo Beach", "Beach", 16.6760, 120.3260, "walk"),
    ("Flotsam and Jetsam", "Restaurant/Food", 16.6760, 120.3240, "walk"),
    ("San Juan Municipal Hall", "Tourist Attraction", 16.6680, 120.3430, "drive"),
    ("Lorma Medical Center", "Hospital", 16.6140, 120.3190, "drive"),
    ("San Fernando City Shopping Center", "Mall", 16.6160, 120.3200, "drive"),
    ("San Fernando Port", "Port/Terminal", 16.6000, 120.3000, "drive"),
)
_PUERTO_PRINCESA = (
    ("Puerto Princesa International Airport", "Airport", 9.7420, 118.7580, "drive"),
    ("Puerto Princesa Baywalk", "Tourist Attraction", 9.7390, 118.7280, "walk"),
    ("Robinsons Place Palawan", "Mall", 9.7680, 118.7450, "drive"),
    ("Immaculate Conception Cathedral", "Tourist Attraction", 9.7390, 118.7350, "walk"),
    ("Ospital ng Palawan", "Hospital", 9.7470, 118.7350, "drive"),
    ("Puerto Princesa City Port", "Port/Terminal", 9.7390, 118.7300, "drive"),
)
_CAMIGUIN = (
    ("Camiguin Airport", "Airport", 9.2530, 124.7070, "drive"),
    ("White Island Sandbar", "Beach", 9.2510, 124.6730, "boat"),
    ("Mambajao Port", "Port/Terminal", 9.2550, 124.7130, "drive"),
    ("Katibawasan Falls", "Tourist Attraction", 9.2180, 124.7140, "drive"),
    ("Camiguin General Hospital", "Hospital", 9.2500, 124.7180, "drive"),
    ("Mantigue Island", "Tourist Attraction", 9.1610, 124.7770, "boat"),
)
_CAGAYAN_DE_ORO = (
    ("Laguindingan Airport", "Airport", 8.6120, 124.4560, "drive"),
    ("Limketkai Center", "Mall", 8.4850, 124.6570, "drive"),
    ("Gaston Park", "Tourist Attraction", 8.4800, 124.6450, "walk"),
    ("Cagayan de Oro Port", "Port/Terminal", 8.4830, 124.6480, "drive"),
    ("Maria Reyna-Xavier University Hospital", "Hospital", 8.4850, 124.6400, "drive"),
    ("Macahambus Cave", "Tourist Attraction", 8.4520, 124.6650, "drive"),
)

_PLACE_GROUPS = {
    "cebu-grand": _CEBU_CITY,
    "mactan-cove": _MACTAN,
    "moalboal-house": _MOALBOAL,
    "manila-heritage": _MANILA,
    "makati-house": _MAKATI,
    "baguio-pines": _BAGUIO,
    "tagaytay-ridge": _TAGAYTAY,
    "boracay-sands": _BORACAY,
    "elnido-tide": _EL_NIDO,
    "coron-lagoon": _CORON,
    "panglao-garden": _PANGLAO,
    "siargao-palm": _SIARGAO,
    "davao-city": _DAVAO,
    "vigan-sample": _VIGAN,
    "banaue-sample": _BANAUE,
    "la-union-sample": _LA_UNION,
    "puerto-princesa-sample": _PUERTO_PRINCESA,
    "camiguin-sample": _CAMIGUIN,
    "cagayan-de-oro-sample": _CAGAYAN_DE_ORO,
}

# Distinct fictional hotel pins, placed in the named destination districts.
HOTEL_LOCATION_DATA = {
    "cebu-grand": (10.3150, 123.8930, "Escario Street, Cebu City, Cebu"),
    "mactan-cove": (10.3000, 124.0040, "Punta Engaño coast, Lapu-Lapu City, Cebu"),
    "moalboal-house": (9.9440, 123.3910, "Panagsama Road, Moalboal, Cebu"),
    "manila-heritage": (14.5928, 120.9835, "San Miguel district, Manila, Metro Manila"),
    "makati-house": (14.5535, 121.0195, "Legazpi Village, Makati City, Metro Manila"),
    "baguio-pines": (16.4180, 120.6100, "Outlook Drive, Baguio City, Benguet"),
    "tagaytay-ridge": (14.1150, 120.9650, "Tagaytay Ridge, Tagaytay City, Cavite"),
    "boracay-sands": (11.9700, 121.9180, "Station 1, Boracay Island, Malay, Aklan"),
    "elnido-tide": (11.1760, 119.3940, "Corong-Corong, El Nido, Palawan"),
    "coron-lagoon": (11.9990, 120.2040, "Mount Tapyas foothills, Coron, Palawan"),
    "panglao-garden": (9.5550, 123.7700, "Danao coast, Panglao Island, Bohol"),
    "siargao-palm": (9.7840, 126.1580, "General Luna, Siargao Island, Surigao del Norte"),
    "davao-city": (7.1170, 125.6450, "Lanang district, Davao City, Davao del Sur"),
    "vigan-sample": (17.5745, 120.3900, "Vigan City, Ilocos Sur"),
    "banaue-sample": (16.9110, 121.0590, "Banaue town center, Ifugao"),
    "la-union-sample": (16.6800, 120.3300, "San Juan, La Union"),
    "puerto-princesa-sample": (9.7400, 118.7350, "Puerto Princesa City, Palawan"),
    "camiguin-sample": (9.2500, 124.7200, "Mambajao, Camiguin"),
    "cagayan-de-oro-sample": (8.4800, 124.6500, "Cagayan de Oro City, Misamis Oriental"),
}


def nearby_specs(hotel_id):
    """Return the curated landmark tuples for one catalog hotel."""
    return _PLACE_GROUPS[hotel_id]
