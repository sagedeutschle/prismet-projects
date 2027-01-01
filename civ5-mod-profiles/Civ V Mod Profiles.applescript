set switcherPath to POSIX path of (choose file with prompt "Choose civ5-profile-switch.sh")

set profileChoices to {"Stable - switch and launch", "Unstable Native - switch and launch", "Vanilla - switch and launch", "Stable - switch only", "Unstable Native - switch only", "Vanilla - switch only", "Status", "Launch Civ V only"}
set picked to choose from list profileChoices with title "Civ V Mod Profiles" with prompt "Choose a Civ V profile:" default items {"Stable - switch and launch"} without multiple selections allowed

if picked is false then
	return
end if

set pickedText to item 1 of picked
set shellCommand to quoted form of switcherPath

if pickedText is "Stable - switch and launch" then
	set shellCommand to shellCommand & " stable-launch"
else if pickedText is "Unstable Native - switch and launch" then
	set shellCommand to shellCommand & " unstable-launch"
else if pickedText is "Vanilla - switch and launch" then
	set shellCommand to shellCommand & " vanilla-launch"
else if pickedText is "Stable - switch only" then
	set shellCommand to shellCommand & " stable"
else if pickedText is "Unstable Native - switch only" then
	set shellCommand to shellCommand & " unstable"
else if pickedText is "Vanilla - switch only" then
	set shellCommand to shellCommand & " vanilla"
else if pickedText is "Status" then
	set shellCommand to shellCommand & " status"
else if pickedText is "Launch Civ V only" then
	set shellCommand to shellCommand & " launch"
end if

try
	set resultText to do shell script shellCommand
	display dialog resultText with title "Civ V Mod Profiles" buttons {"OK"} default button "OK"
on error errText number errNum
	display dialog errText with title "Civ V Mod Profiles Error" buttons {"OK"} default button "OK" with icon caution
end try
