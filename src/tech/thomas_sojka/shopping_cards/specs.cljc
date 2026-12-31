(ns tech.thomas-sojka.shopping-cards.specs
  (:require [clojure.spec.alpha :as s]))

(s/def :app/id (s/and string? #(> (count %) 0)))

(def shop-categories
  [[:ingredient-category/obst "Obst"]
   [:ingredient-category/gemüse "Gemüse"]
   [:ingredient-category/getränke "Getränke"]
   [:ingredient-category/tiefkühl "Tiefkühl"]
   [:ingredient-category/brot&co "Brot & Co."]
   [:ingredient-category/international "International"]
   [:ingredient-category/konserven "Konserven"]
   [:ingredient-category/gewürze "Gewürze"]
   [:ingredient-category/kaffee "Kaffee"]
   [:ingredient-category/müsli&co "Müsli & Co."]
   [:ingredient-category/kühlregal-1 "Kühlregal 1"]
   [:ingredient-category/nudeln "Nudeln"]
   [:ingredient-category/hygiene "Hygiene"]
   [:ingredient-category/reinigung "Reinigung"]
   [:ingredient-category/käse&co "Käse"]
   [:ingredient-category/süßigkeiten "Süßigkeiten"]
   [:ingredient-category/milch&co "Milchprodukte"]])

(def kitchen-locations
  [["cupboard" "Schrank"]
   ["fridge" "Kühlschrank"]
   ["above-oven" "Über dem Ofen"]
   ["in-oven" "Im Ofen"]
   ["freezer" "Gefrierfach"]
   ["under-sink" "Unterspüle"]
   ["fruit-bowl" "Obstschale"]
   ["spice-compartment" "Gewürzfach"]])

(def shops
  [["penny" "Penny"]
   ["rewe" "Rewe"]
   ["netto" "Netto"]
   ["amazon" "Amazon"]])

(def default-shop "penny")
(def shop-labels (into {} shops))

(defn shop [{:ingredient/keys [shop]}]
  (if (contains? shop-labels shop) shop default-shop))

(s/def :ingredient/shop (set (map first shops)))

(defn custom-group? [id]
  (boolean (and (string? id) (re-matches #"custom-[0-9a-f-]{36}" id))))

(s/def :ingredient/kitchen-location
  (s/or :default (set (map first kitchen-locations)) :custom custom-group?))

(def category-labels (into {} shop-categories))

(def ingredient-categorys
  (into #{:ingredient-category/beilage
          :ingredient-category/backen :ingredient-category/fleisch
          :ingredient-category/wursttheke :ingredient-category/eier
          :ingredient-category/kosmetik}
        (keys category-labels)))

(defn check-pantry? [{:ingredient/keys [category check-pantry?]}]
  (if (some? check-pantry?)
    check-pantry?
    (not (#{:ingredient-category/backen :ingredient-category/gewürze} category))))

(s/def :ingredient/check-pantry? boolean?)
(s/def :ingredient/category-reviewed? boolean?)
(s/def :ingredient/id :app/id)
(s/def :ingredient/category
  (s/or :default ingredient-categorys
        :custom #(and (keyword? %) (= "ingredient-category" (namespace %))
                      (custom-group? (name %)))))
(s/def :ingredient/name string?)
(s/def :ingredient/ingredient (s/keys :req [:ingredient/id :ingredient/name
                                            :ingredient/category]
                                    :opt [:ingredient/kitchen-location :ingredient/check-pantry?
                                          :ingredient/category-reviewed? :ingredient/shop]))
(s/def :ingredient/ingredients (s/coll-of :ingredient/ingredient))

(s/def :cooked-with/ingredient :ingredient/id)
(s/def :cooked-with/amount float?)
(s/def :cooked-with/amount-desc string?)
(s/def :cooked-with/unit string?)
(s/def :cooked-with/cooked-with
  (s/keys :req [:cooked-with/ingredient]
          :opt [:cooked-with/amount-desc
                :cooked-with/unit
                :cooked-with/amount]))

(s/def :recipe/id :app/id)
(s/def :recipe/name string?)
(s/def :recipe/type #{:recipe-type/normal :recipe-type/misc :recipe-type/fast :recipe-type/rare
                      :recipe-type/party-food})
(s/def :recipe/image string?)
(s/def :recipe/link (s/nilable string?))
(s/def :recipe/inactive boolean?)
(s/def :recipe/cooked-with (s/coll-of :cooked-with/cooked-with))

(s/def :recipe/recipe (s/keys :req [:recipe/type
                                    :recipe/id
                                    :recipe/name
                                    :recipe/image]
                              :opt [:recipe/link :recipe/inactive
                                    :recipe/cooked-with]))
(s/def :recipe/recipes (s/coll-of :recipe/recipe))
