-- Decks of cards as plain data, so they can live in game state.
--
-- A card definition is a table with an `id` and a `count` (how many copies the deck holds), plus
-- whatever the game needs (title, text, kind, value...). A deck in state only holds definition
-- ids; the definitions themselves stay in the game script.
--
--   local pile = deck.new(CARDS, ctx.rng)        -- shuffled
--   local drawn = deck.draw(pile, ctx.rng, 3)     -- list of ids; reshuffles the discards when empty
--   deck.discard(pile, { "veto" })

local deck = {}

function deck.new(definitions, rng)
  local draw = {}
  for _, definition in ipairs(definitions) do
    for _ = 1, definition.count or 1 do draw[#draw + 1] = definition.id end
  end
  rng.shuffle(draw)
  return { draw = draw, discard = {} }
end

-- Draws up to n card ids. When the draw pile runs out, the discard pile is shuffled into it.
function deck.draw(pile, rng, n)
  local drawn = {}
  for _ = 1, n do
    if #pile.draw == 0 then
      if #pile.discard == 0 then break end
      pile.draw, pile.discard = rng.shuffle(pile.discard), {}
    end
    drawn[#drawn + 1] = table.remove(pile.draw)
  end
  return drawn
end

function deck.discard(pile, ids)
  for _, id in ipairs(ids) do pile.discard[#pile.discard + 1] = id end
end

-- Definitions by id, for looking cards up.
function deck.index(definitions)
  local by_id = {}
  for _, definition in ipairs(definitions) do by_id[definition.id] = definition end
  return by_id
end

return deck
