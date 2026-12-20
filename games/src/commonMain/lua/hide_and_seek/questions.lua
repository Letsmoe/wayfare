-- The questions seekers can ask. Each variant can be asked once per hiding round.
--
-- reward:    the hiders draw `draw` cards and keep `keep` of them when they answer on time
-- answer_ms: how long the hiders have to answer
-- answers:   the possible answers, which are also the buttons the hiders see; a photo
--            question is answered with a photo instead
-- The hiders' phones answer every question except photos on their own (see game.lua, automate).

local MINUTE = 60 * 1000

return {
  {
    id = "radius",
    title = "Radius",
    reward = { draw = 2, keep = 1 },
    answer_ms = 5 * MINUTE,
    answers = { "yes", "no" },
    variants = {
      { id = "250", meters = 250, label = "250 m" },
      { id = "500", meters = 500, label = "500 m" },
      { id = "1000", meters = 1000, label = "1 km" },
      { id = "2000", meters = 2000, label = "2 km" },
      { id = "5000", meters = 5000, label = "5 km" },
      { id = "10000", meters = 10000, label = "10 km" },
    },
    text = function(variant) return "Are you within " .. variant.label .. " of me?" end,
  },
  {
    id = "warmer",
    title = "Warmer or colder",
    reward = { draw = 2, keep = 1 },
    answer_ms = 5 * MINUTE,
    answers = { "warmer", "colder" },
    -- The seeker marks a starting point first, then travels at least `meters` before asking.
    variants = {
      { id = "500", meters = 500, label = "after 500 m" },
      { id = "2000", meters = 2000, label = "after 2 km" },
      { id = "10000", meters = 10000, label = "after 10 km" },
    },
    text = function(variant)
      return "I moved " .. variant.label:gsub("^after ", "") .. " from my mark. Am I closer to you now?"
    end,
  },
  {
    id = "same",
    title = "Same as me",
    reward = { draw = 3, keep = 1 },
    answer_ms = 5 * MINUTE,
    answers = { "yes", "no" },
    variants = {
      { id = "station", label = "nearest station" },
      { id = "district", label = "district", needs = "districts" },
    },
    text = function(variant) return "Is your " .. variant.label .. " the same as mine?" end,
  },
  {
    id = "closer",
    title = "Closer than me",
    reward = { draw = 3, keep = 1 },
    answer_ms = 5 * MINUTE,
    answers = { "yes", "no" },
    -- The seeker picks a landmark on the map when asking.
    variants = {
      { id = "1", label = "first landmark" },
      { id = "2", label = "second landmark" },
      { id = "3", label = "third landmark" },
    },
    text = function() return "Are you closer to my landmark than I am?" end,
  },
  {
    id = "photo",
    title = "Photo",
    reward = { draw = 1, keep = 1 },
    answer_ms = 10 * MINUTE,
    photo = true,
    variants = {
      { id = "sky", label = "the sky straight above you" },
      { id = "ground", label = "the ground at your feet" },
      { id = "sign", label = "the nearest street sign" },
      { id = "tallest", label = "the tallest building you can see" },
      { id = "water", label = "the nearest water you can see" },
      { id = "vehicle", label = "the next public transport vehicle you see" },
      { id = "red", label = "something red within ten steps" },
    },
    text = function(variant) return "Send a photo of " .. variant.label .. "." end,
  },
}
