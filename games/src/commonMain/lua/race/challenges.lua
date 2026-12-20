-- The challenge decks of Race. A game picks one with the parameter `deck` ("general" or
-- "brisbane"), or passes its own list in the parameter `challenges`.
--
-- cards: how many card pulls the challenge pays (1 to 5); the team keeps one of them.
-- kind:  always "challenge"; the app may colour a card by it.
--
-- `general` is the city-neutral version of the Brisbane sheet: the same challenges with the local
-- parts replaced by things every city has. `brisbane` is the sheet's own list. Posting "in the
-- Discord" on the sheet becomes posting in the app.

local general = {
  -- 5 pulls
  { id = "wild_animal", kind = "challenge", cards = 5, title = "Wild Native Animal",
    text = "Photograph a wild native animal of this region (not in a zoo or sanctuary)." },

  -- 4 pulls
  { id = "train_spotting", kind = "challenge", cards = 4, title = "Train Spotting",
    text = "One teammate waits on a platform or bridge; the other rides a train past and photographs them. No coordinating where." },
  { id = "house_of_cards", kind = "challenge", cards = 4, title = "House of Cards on the Move",
    text = "Build a two-storey house of cards on a moving bus, tram or train." },

  -- 3 pulls
  { id = "water_creature", kind = "challenge", cards = 3, title = "Catch Anything Other Than a Fish",
    text = "Catch a creature that is not a fish (unless you can identify it as a pest species) in a river, creek or pond in your zone." },
  { id = "name_trail", kind = "challenge", cards = 3, title = "Name Trail",
    text = "Visit 3 neighbourhoods in your zone whose names come from a local Indigenous language. At each, film your team at a sign or station with the name, saying it and what it means." },
  { id = "landmark_photo", kind = "challenge", cards = 3, title = "Local Icon",
    text = "Photograph a famous landmark in your zone and post it in the app. Another team must name it." },
  { id = "geocache", kind = "challenge", cards = 3, title = "Geocache",
    text = "Find a geocache in your zone." },
  { id = "draw_landmark", kind = "challenge", cards = 3, title = "Draw a Landmark",
    text = "Draw a famous bridge or building of this city from memory and post it in the app. Another team must name it." },
  { id = "recreate_scene", kind = "challenge", cards = 3, title = "Recreate a Scene",
    text = "Recreate a scene from a well-known local film or show at a real spot from it and post it in the app. Another team must name the scene." },
  { id = "hide_in_green", kind = "challenge", cards = 3, title = "Bamboozle in the Bushes",
    text = "Hide a teammate in dense greenery and post a photo in the app. If the other teams cannot find them within 30 seconds, you pass." },
  { id = "mystery_item", kind = "challenge", cards = 3, title = "Mystery Item",
    text = "Before the race, each team writes down a mystery item. Draw this and you must find another team's item." },
  { id = "scavenger_hunt", kind = "challenge", cards = 3, title = "Local Scavenger Hunt",
    text = "Photograph 4 of: a tree in flower, a sign for a local drink, a local sports team's colours, a tall tower, a mural, a statue." },
  { id = "two_birds", kind = "challenge", cards = 3, title = "Two Birds",
    text = "Photograph two different kinds of wild bird in the same frame." },

  -- 2 pulls
  { id = "heritage_hunt", kind = "challenge", cards = 2, title = "Heritage Hunt",
    text = "Find a place in your zone on the heritage register. Post a photo and one fact from its listing in the app." },
  { id = "wildlife_bingo", kind = "challenge", cards = 2, title = "Wildlife Bingo",
    text = "In one zone, photograph 3 different wild animals (not pets or farm animals)." },
  { id = "inside_the_tree", kind = "challenge", cards = 2, title = "Inside the Tree",
    text = "Get your whole team standing inside the roots or branches of one big old tree." },
  { id = "three_ways", kind = "challenge", cards = 2, title = "Three Modes in One Hour",
    text = "Ride three different kinds of public transport within one hour." },
  { id = "three_modes_photo", kind = "challenge", cards = 2, title = "Three Modes in One Photo",
    text = "Photograph three different modes of transport in the same photo." },
  { id = "record_sound", kind = "challenge", cards = 2, title = "Record a City Sound",
    text = "Record a bird, a bell, a horn or a clock tower and post it in the app. Another team must name it from the audio." },
  { id = "three_landmarks", kind = "challenge", cards = 2, title = "Three Landmarks in One Shot",
    text = "Get three well-known landmarks and your whole team into one photo." },
  { id = "leave_by_boat", kind = "challenge", cards = 2, title = "Leave Your Zone by Boat",
    text = "Leave your zone on a ferry or boat and stay on for at least 20 minutes. This unlocks the zone you left." },
  { id = "cross_water", kind = "challenge", cards = 2, title = "Cross Without a Bridge",
    text = "Cross a river or canal on anything that is not a bridge." },
  { id = "skip_stone", kind = "challenge", cards = 2, title = "Skip a Stone",
    text = "On a river or a creek: at least 4 skips in one throw. One official throw every 5 minutes." },
  { id = "blindfold_melon", kind = "challenge", cards = 2, title = "Suikawari Without the Melon",
    text = "Blindfolded and spun three times, touch a target your teammate picked 20 m away, guided only by their voice." },
  { id = "mind_meld", kind = "challenge", cards = 2, title = "Mind Meld at a Lookout",
    text = "At a lookout or viewpoint, both say a word at once; repeat with your two words until you match. No word can be said twice. 10 rounds max." },

  -- 1 pull
  { id = "dunk", kind = "challenge", cards = 1, title = "Dunk",
    text = "Get every teammate's whole head under the water at a public pool or beach." },
  { id = "bin_it", kind = "challenge", cards = 1, title = "Bin It",
    text = "Throw your own rubbish into a bin from at least 5 m. One throw a minute; pick up your misses." },
  { id = "stilts", kind = "challenge", cards = 1, title = "Stilts",
    text = "From the street, photograph your whole team in front of a house on stilts tall enough to stand under." },
  { id = "book_swap", kind = "challenge", cards = 1, title = "Book Swap",
    text = "Swap a book at a Little Free Library (bring one to leave)." },
  { id = "get_free", kind = "challenge", cards = 1, title = "Get Something Free",
    text = "Get something for free." },
  { id = "ride_ferry", kind = "challenge", cards = 1, title = "Ride a Ferry",
    text = "Ride a public ferry or water taxi." },
}

local brisbane = {
  { id = "wild_koala", kind = "challenge", cards = 5, title = "Wild Koala",
    text = "Photograph a wild koala (not in a sanctuary)." },
  { id = "train_spotting", kind = "challenge", cards = 4, title = "Train Spotting",
    text = "One teammate waits on a platform or bridge; the other rides a train past and photographs them. No coordinating where." },
  { id = "house_of_cards", kind = "challenge", cards = 4, title = "House of Cards on the Move",
    text = "Build a two-storey house of cards on a moving bus or train." },
  { id = "not_a_fish", kind = "challenge", cards = 3, title = "Catch Anything Other Than a Fish",
    text = "Catch a non-living creature (unless you can identify it as a pest species) in the Brisbane River or a stream that flows into it." },
  { id = "name_trail", kind = "challenge", cards = 3, title = "Name Trail",
    text = "Visit 3 suburbs in your zone whose names come from a local Aboriginal language. At each, film your team at a sign or station with the name, saying it and what it means (as recorded in the Queensland place names search or by the State Library)." },
  { id = "q150_icon", kind = "challenge", cards = 3, title = "Q150 Icon",
    text = "Photograph one of the Q150 Icons below and post it in the app. Another team must name the icon. "
      .. "Places: Story Bridge (Fortitude Valley to Kangaroo Point; Bush Capital, Southside); "
      .. "Brisbane City Hall (King George Square; Bush Capital); St John's Cathedral (Ann Street, city; Bush Capital); "
      .. "Old Museum (Bowen Hills; Bush Capital); Ekka (the Showgrounds, Bowen Hills; Bush Capital); "
      .. "XXXX Brewery (Milton; Bush Capital); Lang Park (Suncorp Stadium, Milton; Bush Capital); "
      .. "Wally Lewis, Allan Langer (their statues at Suncorp Stadium; Bush Capital); Tilt Train (Roma Street station; Bush Capital); "
      .. "Neville Bonner, first Aboriginal parliamentarian (Neville Bonner Bridge, city to South Bank; Bush Capital, Southside); "
      .. "Clem Jones (the CLEM7 tunnel, named after him; Bush Capital, Southside); South Bank Parklands (South Brisbane; Southside); "
      .. "World Expo '88 (what's left of it at South Bank, e.g. the Nepal Peace Pagoda; Southside); The Gabba (Woolloongabba; Southside); "
      .. "Breakfast Creek Hotel (Albion; North Brisbane); Allan Border (Allan Border Field, Albion; North Brisbane); "
      .. "Gateway Bridge (Eagle Farm to Murarrie; North Brisbane, Eastside); Women's rights chain-up, 1965 (the Regatta Hotel, Toowong; Westside); "
      .. "UQ Great Court (St Lucia; Westside); Lone Pine Koala Sanctuary (Fig Tree Pocket; Westside); "
      .. "Pat Rafter (Pat Rafter Arena, Tennyson; Ice); 1982 Commonwealth Games (QSAC, the old QEII Stadium, Nathan; Boring); "
      .. "Railway comes to Queensland (the first line started in Ipswich: the Workshops Rail Museum, North Ipswich; Ipswich); "
      .. "Charles Kingsford Smith (the Southern Cross memorial at Brisbane Airport; Hard Cunts); "
      .. "Moreton Bay (from the shore: Sandgate, Wynnum, Manly or Cleveland; Northside, Eastside, Redlands). "
      .. "Found all over: Queenslander house, jacaranda tree, cane toad, a summer afternoon storm, "
      .. "backyard BBQ (a park BBQ counts), anything maroon, lamington, Weis fruit bar, mud crab, macadamia nut, Bowen mango, "
      .. "XXXX beer, Bundy Rum (and bear), Lucas' Pawpaw Ointment, Billabong, an SES shed or truck (State Emergency Service), "
      .. "Blue Care, a 1974 flood-height marker." },
  { id = "geocache", kind = "challenge", cards = 3, title = "Geocache",
    text = "Find a geocache in your zone." },
  { id = "draw_a_bridge", kind = "challenge", cards = 3, title = "Draw a Bridge",
    text = "Draw a Brisbane River bridge from memory and post it in the app. Another team must name which bridge it is." },
  { id = "evoke_bluey", kind = "challenge", cards = 3, title = "Evoke Bluey",
    text = "Recreate a Bluey scene at a real Brisbane spot from the show and post it in the app. Another team must name the episode." },
  { id = "bamboozle_mangroves", kind = "challenge", cards = 3, title = "Bamboozle in the Mangroves",
    text = "Hide a teammate in mangroves and post a photo in the app. If the other teams can't find them within 30 seconds, you pass." },
  { id = "mystery_item", kind = "challenge", cards = 3, title = "Mystery Item",
    text = "Before the race, each team writes down a mystery item. Draw this and you must find another team's item." },
  { id = "scavenger_hunt", kind = "challenge", cards = 3, title = "Brisbane Scavenger Hunt",
    text = "Photograph 4 of: a Queenslander on stumps, a jacaranda, a XXXX sign, a Broncos jersey, the Wheel of Brisbane, a Bluey." },
  { id = "bin_chicken_turkey", kind = "challenge", cards = 3, title = "Bin Chicken & Turkey",
    text = "Photograph an ibis and a brush turkey in the same frame." },
  { id = "heritage_hunt", kind = "challenge", cards = 2, title = "Heritage Hunt",
    text = "Find a place in your zone on the Queensland Heritage Register. Post a photo and one fact from its listing in the app." },
  { id = "backyard_bingo", kind = "challenge", cards = 2, title = "Backyard Bingo",
    text = "In one zone, photograph 3 of: a water dragon, a lorikeet, a possum, a kookaburra, a flying fox, a cane toad." },
  { id = "inside_the_fig", kind = "challenge", cards = 2, title = "Inside the Fig",
    text = "Get your whole team standing inside the roots of one Moreton Bay fig." },
  { id = "three_ways", kind = "challenge", cards = 2, title = "Three Ways",
    text = "Ride a bus, a train and a ferry within one hour." },
  { id = "three_modes_photo", kind = "challenge", cards = 2, title = "Three Modes in One Photo",
    text = "Photograph three different modes of transport in the same photo." },
  { id = "brisbane_sound", kind = "challenge", cards = 2, title = "Record a Brisbane Sound",
    text = "Record an ibis, a kookaburra, a CityCat horn or the City Hall clock and post it in the app. Another team must name it from the audio." },
  { id = "three_bridges", kind = "challenge", cards = 2, title = "Three Bridges in One Shot",
    text = "Get three river bridges and your whole team into one photo." },
  { id = "leave_by_boat", kind = "challenge", cards = 2, title = "Leave Your Zone by Boat",
    text = "Leave your zone on a ferry and stay on for at least 20 minutes. This unlocks the zone you left." },
  { id = "cross_without_bridge", kind = "challenge", cards = 2, title = "Cross Without a Bridge",
    text = "Cross the river on anything that isn't a bridge." },
  { id = "skip_a_stone", kind = "challenge", cards = 2, title = "Skip a Stone",
    text = "On the river or a creek that runs into it: at least 4 skips in one throw. One official throw every 5 minutes." },
  { id = "suikawari", kind = "challenge", cards = 2, title = "Suikawari Without the Melon",
    text = "Blindfolded and spun three times, touch a target your teammate picked 20 m away, guided only by their voice." },
  { id = "mind_meld", kind = "challenge", cards = 2, title = "Mind Meld at a Lookout",
    text = "At a lookout or river viewpoint, both say a word at once; repeat with your two words until you match. No word can be said twice. 10 rounds max." },
  { id = "streets_beach", kind = "challenge", cards = 1, title = "Dunk at Streets Beach",
    text = "Get every teammate's whole head under the water at Streets Beach." },
  { id = "bin_it", kind = "challenge", cards = 1, title = "Bin It",
    text = "Throw your own rubbish into a bin from at least 5 m. One throw a minute; pick up your misses." },
  { id = "stilts", kind = "challenge", cards = 1, title = "Stilts",
    text = "From the street, photograph your whole team in front of a Queenslander on stumps tall enough to stand under." },
  { id = "book_swap", kind = "challenge", cards = 1, title = "Book Swap",
    text = "Swap a book at a Little Free Library (bring one to leave)." },
  { id = "get_free", kind = "challenge", cards = 1, title = "Get Something Free",
    text = "Get something for free." },
  { id = "citydog", kind = "challenge", cards = 1, title = "Ride a CityDog",
    text = "Ride one of the CityDog ferries." },
}

return { general = general, brisbane = brisbane }
