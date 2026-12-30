(ns tech.thomas-sojka.shopping-cards.bank-holidays
  (:require ["date-fns" :refer (addDays getDate getMonth getYear)]
            [re-frame.core :refer [reg-event-db reg-sub]]))

(def easter-sundays
  {2025 [4 20]
   2026 [4 5]
   2027 [3 28]
   2028 [4 16]
   2029 [4 1]})

(defn- movable-holidays []
  (for [[year [month day]] easter-sundays
        [offset name] [[-2 "Karfreitag"]
                       [1 "Ostermontag"]
                       [39 "Christi Himmelfahrt"]
                       [50 "Pfingstmontag"]
                       [60 "Fronleichnam"]]
        :let [date (addDays (js/Date. year (dec month) day) offset)]]
    {:name name :year year :month (inc (getMonth date)) :day (getDate date)}))

(reg-event-db :bank-holidays/init
  (fn [db]
    (assoc db :bank-holidays
           (into #{{:name "Neujahr" :month 1 :day 1}
                   {:name "Heilige drei Könige" :month 1 :day 6}
                   {:name "Tag der Arbeit" :month 5 :day 1}
                   {:name "Mariä Himmelfahrt" :month 8 :day 15}
                   {:name "Tag der deutschen Einheit" :month 10 :day 3}
                   {:name "Allerheiligen" :month 11 :day 1}
                   {:name "1. Weihnachtsfeiertag" :month 12 :day 25}
                   {:name "2. Weihnachtsfeiertag" :month 12 :day 26}}
                 (movable-holidays)))))

(reg-sub :bank-holidays/bavaria
 (fn [db]
   (filter
    #(or (nil? (:states %)) ((:states %) :by))
    (:bank-holidays db))))

(reg-sub :bank-holiday
  :<- [:bank-holidays/bavaria]
  (fn [bank-holidays [_ date]]
    (some (fn [{:keys [year month day name]}]
            (when (and (or (nil? year) (= year (getYear date)))
                       (= month (inc (getMonth date)))
                       (= day (getDate date)))
              name))
          bank-holidays)))
